-- ============================================================================
-- Public Complaint Intelligence — complete database rebuild script
-- ============================================================================
-- Purpose : THE single authoritative setup script. Import into a completely
--           empty MySQL server with no manual steps:
--             mysql -u root < database/schema_setup.sql
--           Legacy installers for the retired 'migration' schema live in
--           database/legacy/ and must NOT be imported on fresh setups
--           (upgrade_legacy_complaints.sql ALTERs a table it never creates,
--            which is the historical source of import error #1146).
-- Engine  : MySQL 8 / MariaDB (XAMPP). InnoDB throughout.
--
-- FINAL ARCHITECTURE (authentication split, one authoritative business store)
--   citizen_portal  — citizen self-service accounts (authentication only)
--   staff_portal    — departments, officer/admin accounts, auth sessions,
--                     password reset tokens (staff authentication + directory)
--   app_data        — shared business data: complaints, citizen comments,
--                     department remarks (ONE authoritative copy, referenced
--                     by every portal through the backend)
--
-- Login/storage rules implemented by the backend:
--   * Registration creates citizen rows (citizen_portal.citizen_users).
--   * Login accepts citizens and staff; bearer sessions live in
--     staff_portal.auth_sessions and reference the account by id + role
--     snapshot (no cross-schema FK is possible, by design).
--   * app_data.complaints.user_id references citizen_portal.citizen_users —
--     the citizen who owns the complaint.
--   * complaint_comments.user_id is an un-enforced cross-domain pointer: any
--     authenticated account may comment in principle, so a FK to the citizen
--     table would silently misattribute officer comments and is omitted.
--
-- Demo passwords are hashed with the application's own PBKDF2 scheme
-- (120,000 iterations, 32-byte key, base64(salt)$base64(key)). No plaintext
-- passwords are stored. See database/DEMO_ACCOUNTS.md.
--
-- Restore from this script at any time:
--   mysql -u root < database/schema_setup.sql
-- ============================================================================

-- ---------------------------------------------------------------------------
-- 0. Tear down previous schemas (order matters: app_data references
--    citizen_portal through FKs, so it must be dropped first)
-- ---------------------------------------------------------------------------
DROP DATABASE IF EXISTS app_data;
DROP DATABASE IF EXISTS citizen_portal;
DROP DATABASE IF EXISTS staff_portal;

CREATE DATABASE citizen_portal CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
CREATE DATABASE staff_portal  CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
CREATE DATABASE app_data      CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;

-- ===========================================================================
-- 1. CITIZEN PORTAL — citizen authentication only
-- ===========================================================================
CREATE TABLE citizen_portal.citizen_users (
    id            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    full_name     VARCHAR(100)    NOT NULL,
    email         VARCHAR(120)    NOT NULL,
    mobile        VARCHAR(15)             DEFAULT NULL,
    password_hash VARCHAR(512)    NOT NULL,
    role          VARCHAR(24)     NOT NULL DEFAULT 'CITIZEN',
    status        VARCHAR(16)     NOT NULL DEFAULT 'ACTIVE',
    ward          VARCHAR(60)             DEFAULT NULL,
    created_at    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP
                                  ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uq_citizen_email  (email),
    UNIQUE KEY uq_citizen_mobile (mobile),
    KEY idx_citizen_status (status)
) ENGINE = InnoDB;

-- ===========================================================================
-- 2. STAFF PORTAL — department directory + staff authentication
-- ===========================================================================

-- Reference data: the departments the application routes complaints to
-- (codes are the canonical tokens produced by DepartmentAssigner).
CREATE TABLE staff_portal.departments (
    code         VARCHAR(40) NOT NULL,
    display_name VARCHAR(80) NOT NULL,
    description  VARCHAR(200)        DEFAULT NULL,
    -- Departments are deactivated, never deleted: complaints.department and
    -- staff_users.department keep their historical routing token (see
    -- database/migrations/2026-10-12_admin_management.sql).
    status       VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',  -- ACTIVE | INACTIVE
    PRIMARY KEY (code),
    KEY idx_departments_status (status)
) ENGINE = InnoDB;

CREATE TABLE staff_portal.staff_users (
    id            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    full_name     VARCHAR(100)    NOT NULL,
    email         VARCHAR(120)    NOT NULL,
    mobile        VARCHAR(15)             DEFAULT NULL,
    password_hash VARCHAR(512)    NOT NULL,
    role          VARCHAR(24)     NOT NULL,           -- OFFICER | ADMIN
    department    VARCHAR(40)             DEFAULT NULL, -- NULL for admins
    status        VARCHAR(16)     NOT NULL DEFAULT 'ACTIVE',
    designation   VARCHAR(80)             DEFAULT NULL,
    created_at    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP
                                  ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uq_staff_email  (email),
    UNIQUE KEY uq_staff_mobile (mobile),
    KEY idx_staff_role (role),
    CONSTRAINT fk_staff_department
        FOREIGN KEY (department) REFERENCES staff_portal.departments (code)
) ENGINE = InnoDB;

-- Bearer-token sessions for BOTH portals. account_role selects the schema the
-- account lives in, so no cross-schema foreign key is required.
CREATE TABLE staff_portal.auth_sessions (
    id                 BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    token_hash         VARCHAR(64)     NOT NULL,
    account_id         BIGINT UNSIGNED NOT NULL,
    account_role       VARCHAR(24)     NOT NULL,
    account_department VARCHAR(40)             DEFAULT NULL,
    account_name       VARCHAR(100)            DEFAULT NULL,
    account_email      VARCHAR(120)            DEFAULT NULL,
    expires_at         DATETIME        NOT NULL,
    created_at         DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uq_session_token (token_hash),
    KEY idx_session_account (account_id, account_role),
    KEY idx_session_expires (expires_at)
) ENGINE = InnoDB;

CREATE TABLE staff_portal.password_reset_tokens (
    id           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    token_hash   VARCHAR(64)     NOT NULL,
    account_id   BIGINT UNSIGNED NOT NULL,
    account_role VARCHAR(24)     NOT NULL,
    expires_at   DATETIME        NOT NULL,
    created_at   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uq_reset_token (token_hash),
    KEY idx_reset_account (account_id, account_role)
) ENGINE = InnoDB;

-- Email OTP password recovery: one row per outstanding 6-digit code.
-- otp_hash is a PBKDF2 hash (never the code itself); attempts/max_attempts
-- bound guessing and consumed_at is set by a conditional UPDATE, which is what
-- makes a code single-use even under concurrent verification. A successful
-- verification mints a row in password_reset_tokens above, so the old
-- token/link flow is retained as the fallback and both can coexist.
CREATE TABLE staff_portal.password_reset_otps (
    id           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    account_id   BIGINT UNSIGNED NOT NULL,
    account_role VARCHAR(24)     NOT NULL,
    otp_hash     VARCHAR(255)    NOT NULL,
    attempts     INT             NOT NULL DEFAULT 0,
    max_attempts INT             NOT NULL DEFAULT 5,
    expires_at   DATETIME        NOT NULL,
    consumed_at  DATETIME        DEFAULT NULL,
    created_at   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_otp_account (account_id, account_role),
    KEY idx_otp_expires (expires_at)
) ENGINE = InnoDB;

-- User-chosen passwords for the 9 documented demo accounts. The forgot-
-- password flow records the new hash here so the startup demo self-heal
-- restores the user's password (not the seeded literal) after a restart.
-- Without it a reset on a demo account only survived until the next boot.
CREATE TABLE staff_portal.demo_password_overrides (
    id            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    account_email VARCHAR(120)    NOT NULL,
    password_hash VARCHAR(512)    NOT NULL,
    updated_at    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP
                                  ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uq_override_email (account_email)
) ENGINE = InnoDB;

-- ===========================================================================
-- 3. APP DATA — the ONE authoritative store for shared complaint data
-- ===========================================================================
CREATE TABLE app_data.complaints (
    id                VARCHAR(8)     NOT NULL,           -- CMP-nnnn
    user_id           BIGINT UNSIGNED        DEFAULT NULL, -- owning citizen
    description       TEXT           NOT NULL,
    category          VARCHAR(20)            DEFAULT NULL, -- AI category
    problem_type      VARCHAR(100)           DEFAULT NULL,
    analysis_location VARCHAR(200)           DEFAULT NULL,
    location          VARCHAR(200)   NOT NULL DEFAULT '',
    severity          TINYINT UNSIGNED       DEFAULT NULL,
    urgency           VARCHAR(12)            DEFAULT NULL,
    safety_risk       VARCHAR(8)             DEFAULT NULL,
    affected_people   INT UNSIGNED           DEFAULT NULL,
    department        VARCHAR(40)            DEFAULT NULL, -- assigned department
    summary           VARCHAR(500)           DEFAULT NULL,
    suggested_action  VARCHAR(500)           DEFAULT NULL,
    -- Deterministic safety marker from SafetyTriage: NULL for an ordinary AI
    -- classification, STRUCTURAL_COLLAPSE or ELECTRICAL_HAZARD when a confirmed
    -- rule floors the priority at CRITICAL. Kept separate from the AI fields.
    safety_override   VARCHAR(32)            DEFAULT NULL,
    priority_score    TINYINT UNSIGNED       DEFAULT NULL,
    priority_level    VARCHAR(8)             DEFAULT NULL,
    related_count     INT UNSIGNED   NOT NULL DEFAULT 0,
    status            VARCHAR(24)    NOT NULL DEFAULT 'OPEN',
    -- Why a human must review this report (AI failure or uncertain damage).
    -- Displayed separately from the complaint heading and workflow status.
    review_reason     VARCHAR(300)           DEFAULT NULL,
    -- Officer the complaint is assigned to. Cross-schema pointer to
    -- staff_portal.staff_users.id: no FK is possible across schemas (same
    -- rule as auth_sessions.account_id), and the display name is denormalized
    -- the way complaint_remarks.author_name and resolution_by already are, so
    -- the citizen/officer views never need a second lookup.
    assigned_officer_id   BIGINT UNSIGNED      DEFAULT NULL,
    assigned_officer_name VARCHAR(100)         DEFAULT NULL,
    assigned_at           DATETIME             DEFAULT NULL,
    created_at        DATETIME       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at        DATETIME       NOT NULL DEFAULT CURRENT_TIMESTAMP
                                     ON UPDATE CURRENT_TIMESTAMP,
    analyzed_at       DATETIME               DEFAULT NULL,
    resolution_text   VARCHAR(1000)          DEFAULT NULL,
    resolution_by     VARCHAR(120)           DEFAULT NULL,
    resolution_at     DATETIME               DEFAULT NULL,
    PRIMARY KEY (id),
    KEY idx_complaints_user_created (user_id, created_at),
    KEY idx_complaints_status    (status),
    KEY idx_complaints_category  (category),
    KEY idx_complaints_department (department),
    KEY idx_complaints_assigned_officer (assigned_officer_id),
    CONSTRAINT fk_complaints_citizen
        FOREIGN KEY (user_id) REFERENCES citizen_portal.citizen_users (id)
        ON DELETE SET NULL
) ENGINE = InnoDB;

-- Per-user read receipts for the DERIVED citizen notifications (see
-- com.publiccomplaint.notification.NotificationService). Notification items
-- themselves are never stored — they are derived from real complaint events —
-- so this table is the only notification state that persists.
CREATE TABLE app_data.notification_reads (
    account_id       BIGINT UNSIGNED NOT NULL,
    account_role     VARCHAR(24)     NOT NULL,
    notification_id  VARCHAR(100)    NOT NULL,
    read_at          DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (account_id, account_role, notification_id),
    KEY idx_notification_reads_account (account_id, account_role)
) ENGINE = InnoDB;

CREATE TABLE app_data.complaint_comments (
    id           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    complaint_id VARCHAR(8)      NOT NULL,
    user_id      BIGINT UNSIGNED         DEFAULT NULL, -- commenter (see header note)
    body         TEXT            NOT NULL,
    created_at   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_complaint_comments_complaint (complaint_id, created_at),
    KEY idx_complaint_comments_user (user_id),
    CONSTRAINT fk_comments_complaint
        FOREIGN KEY (complaint_id) REFERENCES app_data.complaints (id)
        ON DELETE CASCADE
) ENGINE = InnoDB;

CREATE TABLE app_data.complaint_remarks (
    id           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    complaint_id VARCHAR(8)      NOT NULL,
    author_name  VARCHAR(120)            DEFAULT NULL, -- denormalized display name
    body         TEXT            NOT NULL,
    created_at   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_complaint_remarks_complaint (complaint_id, created_at),
    CONSTRAINT fk_remarks_complaint
        FOREIGN KEY (complaint_id) REFERENCES app_data.complaints (id)
        ON DELETE CASCADE
) ENGINE = InnoDB;

-- ===========================================================================
-- 4. REFERENCE DATA — departments (required system configuration)
-- ===========================================================================
INSERT INTO staff_portal.departments (code, display_name, description) VALUES
    ('ROAD_DEPARTMENT',          'Road & Infrastructure',        'Potholes, damaged carriageways, footpaths and road safety works.'),
    ('WATER_DEPARTMENT',         'Water & Sewerage',             'Pipeline leaks, supply interruptions and water quality issues.'),
    ('ELECTRICAL_DEPARTMENT',    'Electricity & Street Lighting', 'Streetlights, exposed cabling and public electrical fixtures.'),
    ('WASTE_DEPARTMENT',         'Waste Management',             'Garbage collection, littering and public bin maintenance.'),
    ('DRAINAGE_DEPARTMENT',      'Drainage & Storm Water',       'Choked drains, waterlogging and storm water overflow.'),
    ('TRAFFIC_DEPARTMENT',       'Traffic Management',           'Signage, signals, unmarked speed breakers and road furniture.'),
    ('PUBLIC_SAFETY_DEPARTMENT', 'Public Safety',                'Unsafe structures, hazards and public safety risks.'),
    ('PARK_DEPARTMENT',          'Parks & Recreation',           'Park upkeep, benches, play equipment and green spaces.'),
    ('GENERAL_ADMINISTRATION',   'General Administration',       'Issues outside the scope of a specialized department.');

-- ===========================================================================
-- 5. DEMO ACCOUNTS
--    Passwords (documented in database/DEMO_ACCOUNTS.md):
--      citizens  -> Citizen@123   officers -> Officer@123   admin -> Admin@123
--    Hashes generated with the application PBKDF2 scheme and verified against
--    com.publiccomplaint.auth.PasswordHasher.
-- ===========================================================================
INSERT INTO citizen_portal.citizen_users
    (id, full_name, email, mobile, password_hash, role, status, ward, created_at, updated_at) VALUES
    (1, 'Arjun Mehta',      'arjun.mehta@example.com',      '9820011234', 'ABv8guZofEZDSqKxh4MXJA==$JbsbiHX4t8DqCe4QSuG8yGje/0YoUReh1fI1QpQqoGA=', 'CITIZEN', 'ACTIVE', 'Ward 4 - Shivaji Nagar', '2026-09-19 10:15:00', '2026-09-19 10:15:00'),
    (2, 'Priya Nair',       'priya.nair@example.com',       '9845522331', '8PDerHrejlHlEcEUcCbMFA==$GGc5AEvC3sHen9dqNACIkz1cnSkK7YsoQOITU6KA1/U=', 'CITIZEN', 'ACTIVE', 'Ward 7 - Model Colony',  '2026-09-20 18:42:00', '2026-09-20 18:42:00'),
    (3, 'Rohan Deshpande',  'rohan.deshpande@example.com',  '9730115426', 'V/CBAoGujka4IyQ28JgqVw==$YiGSxmfdWNPVvCzPUzfkpcSKxCrBb5Pfk4POfwUMH7g=', 'CITIZEN', 'ACTIVE', 'Ward 2 - Market Road',   '2026-09-21 09:05:00', '2026-09-21 09:05:00'),
    (4, 'Meera Joshi',      'meera.joshi@example.com',      '9764437890', 'voWO/Lmwqk8X9cMl+VjqXQ==$rnOjwZwXXYdvoHensWVwmWMT5Rz4AdVBZkeJz0UwlgM=', 'CITIZEN', 'ACTIVE', 'Ward 9 - Sector 4',      '2026-09-22 20:31:00', '2026-09-22 20:31:00');

INSERT INTO staff_portal.staff_users
    (id, full_name, email, mobile, password_hash, role, department, status, designation, created_at, updated_at) VALUES
    (1, 'S. Verma',    's.verma@portal.example.com',          '9900112233', 'xOcQVW5b8TIOD+Yce9C+DQ==$mtwLhL8ckZRfpc5ZHdNn6UZAu2goGS5EgyjQHkd+w3Y=', 'ADMIN',    NULL,                   'ACTIVE', 'Municipal Commissioner',  '2026-09-15 09:00:00', '2026-09-15 09:00:00'),
    (2, 'K. Sharma',   'k.sharma@roaddept.example.com',       '9811022445', 'RII8l+1LkztEc97V2WHHYw==$KX6fIpl32HdeN+Vr7/Dejm0+/KN3KXBbKyYMCIqQj08=', 'OFFICER',  'ROAD_DEPARTMENT',      'ACTIVE', 'Junior Engineer',         '2026-09-15 09:05:00', '2026-09-15 09:05:00'),
    (3, 'R. Menon',    'r.menon@waterdept.example.com',       '9812345678', 'j4vRI1U18l6Wc1ltIrkHuQ==$QO0VdpvU1Qt5MnM6LGRGFuA8aszdLBXUZrqfWDBfC+0=', 'OFFICER',  'WATER_DEPARTMENT',     'ACTIVE', 'Section Officer',         '2026-09-15 09:10:00', '2026-09-15 09:10:00'),
    (4, 'P. Iyer',     'p.iyer@electricaldept.example.com',   '9822033551', 'uCif7fluMRt10YjmrVXRBw==$5G+H4/KM3jW98bge8QvG+ivtdD4oo1vcORNJwpiWWbc=', 'OFFICER',  'ELECTRICAL_DEPARTMENT','ACTIVE', 'Lines Supervisor',        '2026-09-15 09:15:00', '2026-09-15 09:15:00'),
    (5, 'D. Kaur',     'd.kaur@wastedept.example.com',        '9834044662', '7VUuB+hW6WXYM/ix88qtcw==$7xH1tGzD8YGshhPAtUypFx5jY2SyufaANu4VWhElGLU=', 'OFFICER',  'WASTE_DEPARTMENT',     'ACTIVE', 'Sanitation Inspector',    '2026-09-15 09:20:00', '2026-09-15 09:20:00');

-- ===========================================================================
-- 6. DEMO COMPLAINTS — full lifecycle coverage
--    statuses demonstrated: OPEN, ANALYZED, UNDER_REVIEW, ASSIGNED,
--    IN_PROGRESS, RESOLVED, CLOSED, REJECTED
--    priority thresholds: LOW < 40 <= MEDIUM < 70 <= HIGH < 90 <= CRITICAL
-- ===========================================================================
INSERT INTO app_data.complaints
    (id, user_id, description, category, problem_type, analysis_location, location,
     severity, urgency, safety_risk, affected_people, department, summary, suggested_action,
     priority_score, priority_level, related_count, status, created_at, updated_at, analyzed_at,
     resolution_text, resolution_by, resolution_at) VALUES
    ('CMP-0001', 1,
     'A large pothole has opened on the main road near the Shivaji Nagar bus stop. It is nearly a foot wide and fills with water whenever it rains, making it hard for two-wheelers to pass safely during evening traffic.',
     'ROAD', 'POTHOLE', 'Shivaji Nagar Bus Stop', 'Shivaji Nagar Main Road, Ward 4',
     8, 'HIGH', 'HIGH', 150, 'ROAD_DEPARTMENT',
     'Deep pothole on the main road near the bus stop posing a traffic safety risk.',
     'Cordon off the stretch and schedule asphalt repair within 48 hours.',
     76, 'HIGH', 1, 'IN_PROGRESS', '2026-09-25 08:40:00', '2026-09-28 11:20:00', '2026-09-25 08:41:00',
     NULL, NULL, NULL),
    ('CMP-0002', 2,
     'Water is leaking continuously from a joint in the pipeline outside Model Colony gate number 2. The leakage has been running for two days and the footpath has started to erode.',
     'WATER', 'PIPELINE_LEAK', 'Model Colony Gate 2', 'Model Colony, Ward 7',
     6, 'MEDIUM', 'MEDIUM', 80, 'WATER_DEPARTMENT',
     'Continuous pipeline leakage eroding the footpath outside Model Colony gate 2.',
     'Dispatch the repair crew to replace the leaking joint and restore the footpath.',
     58, 'MEDIUM', 0, 'RESOLVED', '2026-09-22 09:10:00', '2026-09-26 16:45:00', '2026-09-22 09:11:00',
     'Leaking joint replaced and the eroded footpath section re-concreted. Supply pressure verified normal after the repair.',
     'R. Menon', '2026-09-26 16:45:00'),
    ('CMP-0003', 4,
     'The streetlight poles along Sector 4 market lane have been off for the past week. The entire stretch goes dark after 7 pm and shopkeepers have reported chain-snatching incidents near the pharmacy.',
     'STREETLIGHT', 'STREETLIGHT_OUTAGE', 'Sector 4 Market Lane', 'Sector 4 Market Lane, Ward 9',
     7, 'HIGH', 'MEDIUM', 200, 'ELECTRICAL_DEPARTMENT',
     'Streetlight outage along the market lane creating a night-time safety risk.',
     'Inspect the feeder line and replace the failed lamps along the stretch.',
     71, 'HIGH', 0, 'UNDER_REVIEW', '2026-09-26 19:05:00', '2026-09-27 10:15:00', '2026-09-26 19:06:00',
     NULL, NULL, NULL),
    ('CMP-0004', 3,
     'The public garbage bins near the Market Road vegetable mandi have not been emptied for four days. Waste has spilled onto the footpath and stray cattle are scattering it across the junction every morning.',
     'WASTE', 'GARBAGE_NOT_COLLECTED', 'Market Road Vegetable Mandi', 'Market Road, Ward 2',
     6, 'MEDIUM', 'MEDIUM', 120, 'WASTE_DEPARTMENT',
     'Missed garbage collection at the mandi causing overflow and litter on the junction.',
     'Deploy an additional collection trip and clear the spilled waste.',
     62, 'MEDIUM', 0, 'ASSIGNED', '2026-09-27 07:55:00', '2026-09-28 09:30:00', '2026-09-27 07:56:00',
     NULL, NULL, NULL),
    ('CMP-0005', 1,
     'The storm water drain on the road leading to Shivaji Nagar school is completely choked with construction debris. Rainwater is spilling onto the road and into the school gate during every shower.',
     'DRAINAGE', 'DRAINED_CHOKED', 'Shivaji Nagar School Approach Road', 'Shivaji Nagar, Ward 4',
     7, 'HIGH', 'MEDIUM', 180, 'DRAINAGE_DEPARTMENT',
     'Choked storm water drain flooding the school approach road during rain.',
     'De-silt the drain and remove construction debris from the catchment pit.',
     73, 'HIGH', 1, 'ANALYZED', '2026-09-27 17:25:00', '2026-09-27 17:26:00', '2026-09-27 17:26:00',
     NULL, NULL, NULL),
    ('CMP-0006', 2,
     'The public drinking water tap near the Model Colony park wall has been dripping continuously for over a week. The water is being wasted around the clock and the pavement below has turned slippery.',
     'WATER', 'TAP_LEAK', 'Model Colony Park Wall', 'Model Colony, Ward 7',
     3, 'LOW', 'LOW', 25, 'WATER_DEPARTMENT',
     'Dripping public tap wasting water near the colony park wall.',
     'Replace the tap washer and check the valve seat for wear.',
     28, 'LOW', 0, 'ANALYZED', '2026-09-28 08:20:00', '2026-09-28 08:21:00', '2026-09-28 08:21:00',
     NULL, NULL, NULL),
    ('CMP-0007', 3,
     'The speed breaker near the Market Road school entrance has lost its paint and markings, and vehicles speed over it without slowing down. Children crossing in the morning are at risk.',
     'TRAFFIC', 'UNMARKED_SPEED_BREAKER', 'Market Road School Entrance', 'Market Road, Ward 2',
     6, 'MEDIUM', 'MEDIUM', 100, 'TRAFFIC_DEPARTMENT',
     'Unmarked speed breaker near the school entrance failing to slow traffic.',
     'Repaint and add reflective markings; consider a speed table redesign.',
     54, 'MEDIUM', 1, 'REJECTED', '2026-09-28 12:40:00', '2026-09-29 10:05:00', '2026-09-28 12:41:00',
     NULL, NULL, NULL),
    ('CMP-0008', 4,
     'The construction hoarding around the dug-up footpath in Sector 4 has become unstable and is tilting over the walkway. Pedestrians, especially school children, pass under it every day.',
     'PUBLIC_SAFETY', 'UNSAFE_HOARDING', 'Sector 4 Footpath Worksite', 'Sector 4, Ward 9',
     9, 'CRITICAL', 'HIGH', 300, 'PUBLIC_SAFETY_DEPARTMENT',
     'Unstable construction hoarding overhanging the Sector 4 footpath.',
     'Emergency stabilization of the hoarding and immediate pedestrian diversion.',
     91, 'CRITICAL', 0, 'CLOSED', '2026-09-23 14:10:00', '2026-09-29 09:50:00', '2026-09-23 14:11:00',
     'Hoarding braces reinforced and the site handed back to the contractor with a safety notice issued. Footpath reopened after inspection.',
     'S. Verma', '2026-09-29 09:50:00'),
    ('CMP-0009', 2,
     'Two benches in the Model Colony park near the children play area have broken slats and one has an exposed nail. Families have stopped using that corner of the park.',
     NULL, NULL, NULL, 'Model Colony Park, Ward 7',
     NULL, NULL, NULL, NULL, NULL,
     NULL, NULL,
     NULL, NULL, 0, 'OPEN', '2026-09-29 08:15:00', '2026-09-29 08:15:00', NULL,
     NULL, NULL, NULL);

-- ===========================================================================
-- 7. DEMO COMMENTS / REMARKS — realistic workflow communication.
--    Complaints without entries (CMP-0005, CMP-0006, CMP-0009) demonstrate
--    the empty state of the Comments and Remarks panels.
-- ===========================================================================
INSERT INTO app_data.complaint_comments (complaint_id, user_id, body, created_at) VALUES
    ('CMP-0001', 1,
     'The pothole gets worse every evening when trucks take this route. Two school autos have already skidded near it this week.',
     '2026-09-25 19:30:00'),
    ('CMP-0001', 1,
     'Thank you for the site inspection. Requesting a timeline for the asphalt work.',
     '2026-09-28 18:05:00'),
    ('CMP-0002', 2,
     'Water supply is normal again and the footpath has been re-laid. Thank you for the quick repair.',
     '2026-09-26 20:15:00');

INSERT INTO app_data.complaint_remarks (complaint_id, author_name, body, created_at) VALUES
    ('CMP-0001', 'K. Sharma - Road Department',
     'Site inspection completed. The damaged section has been marked for repair and the asphalt work order has been raised with the maintenance team.',
     '2026-09-26 11:40:00'),
    ('CMP-0002', 'R. Menon - Water Department',
     'Leak isolated and the repair crew scheduled for the next morning slot.',
     '2026-09-23 10:20:00'),
    ('CMP-0002', 'R. Menon - Water Department',
     'Joint replaced and supply pressure verified. Marking the complaint resolved.',
     '2026-09-26 16:40:00'),
    ('CMP-0003', 'P. Iyer - Electrical Department',
     'Feeder inspection is scheduled. Awaiting the lamp stock indent approval.',
     '2026-09-27 10:15:00'),
    ('CMP-0004', 'D. Kaur - Waste Department',
     'Missed trips traced to the vehicle breakdown on 26 Sep. An additional collection trip has been arranged.',
     '2026-09-28 09:30:00'),
    ('CMP-0007', 'S. Verma - General Administration',
     'Rejected after field verification: the speed breaker lies on a private society road handed over to the builder, outside municipal maintenance jurisdiction. The complainant has been advised to approach the society office.',
     '2026-09-29 10:05:00');

-- ===========================================================================
-- 8. Post-setup sanity checks (uncomment to run manually)
-- ===========================================================================
-- SELECT 'citizens' AS check, COUNT(*) AS n FROM citizen_portal.citizen_users
-- UNION ALL SELECT 'staff', COUNT(*) FROM staff_portal.staff_users
-- UNION ALL SELECT 'departments', COUNT(*) FROM staff_portal.departments
-- UNION ALL SELECT 'complaints', COUNT(*) FROM app_data.complaints
-- UNION ALL SELECT 'comments', COUNT(*) FROM app_data.complaint_comments
-- UNION ALL SELECT 'remarks', COUNT(*) FROM app_data.complaint_remarks;
