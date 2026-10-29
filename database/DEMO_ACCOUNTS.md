# Demo accounts — Public Complaint Intelligence

Created by `database/schema_setup.sql`. All nine logins below are re-verified on
every backend start and are exercised by the automated suite (`mvn test` → 70
tests, 0 failures, verified 2026-10-12). The UI is available in English, Hindi and
Marathi — the language selector does not affect accounts or credentials.

All passwords are stored as PBKDF2
hashes (application scheme: 120,000 iterations, 32-byte key,
`base64(salt)$base64(key)`); the plaintext values below exist only here for
demonstration purposes.

## Citizen Portal (`citizen_portal.citizen_users`) — password `Citizen@123`

| Name            | Email                      | Mobile     | Ward                    |
|-----------------|----------------------------|------------|-------------------------|
| Arjun Mehta     | arjun.mehta@example.com    | 9820011234 | Ward 4 - Shivaji Nagar  |
| Priya Nair      | priya.nair@example.com     | 9845522331 | Ward 7 - Model Colony   |
| Rohan Deshpande | rohan.deshpande@example.com| 9730115426 | Ward 2 - Market Road    |
| Meera Joshi     | meera.joshi@example.com    | 9764437890 | Ward 9 - Sector 4       |

## Officer Portal (`staff_portal.staff_users`) — password `Officer@123`

| Name      | Email                            | Department              | Designation         |
|-----------|----------------------------------|-------------------------|---------------------|
| K. Sharma | k.sharma@roaddept.example.com    | ROAD_DEPARTMENT         | Junior Engineer     |
| R. Menon  | r.menon@waterdept.example.com    | WATER_DEPARTMENT        | Section Officer     |
| P. Iyer   | p.iyer@electricaldept.example.com| ELECTRICAL_DEPARTMENT   | Lines Supervisor    |
| D. Kaur   | d.kaur@wastedept.example.com     | WASTE_DEPARTMENT        | Sanitation Inspector|

## Admin Portal (`staff_portal.staff_users`) — password `Admin@123`

| Name     | Email                       | Role  |
|----------|-----------------------------|-------|
| S. Verma | s.verma@portal.example.com  | ADMIN |

## Notes

- These are demonstration accounts only; replace them before any real
  deployment (delete the seed rows or reset the passwords through the
  forgot-password flow).
- Demo dataset: 9 complaints across OPEN / ANALYZED / UNDER_REVIEW / ASSIGNED /
  IN_PROGRESS / RESOLVED / CLOSED / REJECTED, 3 citizen comments, 6 department
  remarks. Regenerate everything with:
  `mysql -u root < database/schema_setup.sql`
- Pre-cleanup snapshot of the previous databases:
  `database/backups/pre-cleanup-2026-09-29.sql`
