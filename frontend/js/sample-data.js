/* =====================================================================
   Static sample data for UI demonstration only.
   This file will be REPLACED by real API responses later — no page or
   helper may write logic that depends on these values.
   ===================================================================== */
window.pcData = (function () {
  "use strict";

  var complaints = [
    {
      id: "CMP-0001",
      citizen: "Aarav Sharma",
      aiConfidence: { category: 91, priority: 84 },
      title: "Deep pothole on College Main Road",
      description: "A large pothole has formed near the college gate. Two motorbikes skidded yesterday evening.",
      category: "Roads & Infrastructure",
      department: "Roads Department",
      location: "College Main Gate, Ward 4",
      status: "submitted",
      priority: null,
      submittedBy: "citizen",
      submittedOn: "2026-09-18",
      updatedOn: "2026-09-18",
      timeline: [
        { title: "Complaint submitted", date: "2026-09-18 09:12", state: "done",
          body: "Received from online citizen portal." }
      ]
    },
    {
      id: "CMP-0002",
      citizen: "Aarav Sharma",
      aiConfidence: { category: 93, priority: 87 },
      title: "Street lights not working on Park Road",
      description: "Three consecutive street lights are out; the stretch is unsafe after 7 pm.",
      category: "Street Lighting",
      department: "Electrical Department",
      location: "Park Road, Ward 7",
      status: "analyzed",
      priority: "high",
      submittedBy: "citizen",
      submittedOn: "2026-09-19",
      updatedOn: "2026-09-20",
      timeline: [
        { title: "Complaint submitted", date: "2026-09-19 18:40", state: "done",
          body: "Received from online citizen portal." },
        { title: "AI analysis completed", date: "2026-09-20 08:05", state: "done",
          body: "Category: Street Lighting · Severity 7 · Safety risk HIGH." },
        { title: "Pending department assignment", date: "", state: "current", body: "" }
      ]
    },
    {
      id: "CMP-0003",
      citizen: "Aarav Sharma",
      aiConfidence: { category: 94, priority: 89 },
      title: "Contaminated water supply in Ward 2",
      description: "Tap water has been discolored since Monday; several families report stomach illness.",
      category: "Water Supply",
      department: "Water Department",
      location: "Ward 2, Blocks A–C",
      status: "assigned",
      priority: "critical",
      submittedBy: "officer",
      submittedOn: "2026-09-19",
      updatedOn: "2026-09-21",
      timeline: [
        { title: "Complaint submitted", date: "2026-09-19 07:55", state: "done", body: "Phone intake, entered by officer." },
        { title: "AI analysis completed", date: "2026-09-19 07:58", state: "done", body: "Category: Water Supply · Severity 9 · Safety risk HIGH." },
        { title: "Assigned to Water Department", date: "2026-09-21 10:15", state: "done", body: "Officer R. Menon accepted the assignment." },
        { title: "Field verification", date: "", state: "current", body: "" }
      ]
    },
    {
      id: "CMP-0004",
      citizen: "Aarav Sharma",
      aiConfidence: { category: 90, priority: 76 },
      title: "Garbage not collected for five days",
      description: "Community bins on Market Street are overflowing; strong smell and stray animals.",
      category: "Waste Management",
      department: "Waste Department",
      location: "Market Street, Ward 3",
      status: "in_progress",
      priority: "medium",
      submittedBy: "citizen",
      submittedOn: "2026-09-15",
      updatedOn: "2026-09-22",
      timeline: [
        { title: "Complaint submitted", date: "2026-09-15 08:20", state: "done", body: "Received from online citizen portal." },
        { title: "AI analysis completed", date: "2026-09-15 08:22", state: "done", body: "Category: Waste Management · Severity 6." },
        { title: "Assigned to Waste Department", date: "2026-09-16 09:00", state: "done", body: "Route supervisor notified." },
        { title: "Collection rescheduled", date: "2026-09-22 14:30", state: "done", body: "Additional pickup arranged for Thursday." },
        { title: "Awaiting resolution confirmation", date: "", state: "current", body: "" }
      ]
    },
    {
      id: "CMP-0005",
      citizen: "Aarav Sharma",
      aiConfidence: { category: 92, priority: 88 },
      title: "Repeated flooding near market",
      description: "Drainage clogged; the same stretch floods every rain. Fourth complaint this month.",
      category: "Drainage",
      department: "Drainage Department",
      location: "Market Street, Ward 3",
      status: "in_progress",
      priority: "high",
      recurrence: true,
      relatedComplaints: ["CMP-0009", "CMP-0012", "CMP-0015"],
      submittedBy: "citizen",
      submittedOn: "2026-09-16",
      updatedOn: "2026-09-21",
      timeline: [
        { title: "Complaint submitted", date: "2026-09-16 11:05", state: "done", body: "Recurrence detected: 4 related complaints." },
        { title: "AI analysis completed", date: "2026-09-16 11:06", state: "done", body: "Recurrence raised priority score by 33 points." },
        { title: "Assigned to Drainage Department", date: "2026-09-17 09:30", state: "done", body: "Desilting crew scheduled." },
        { title: "Work in progress", date: "", state: "current", body: "" }
      ]
    },
    {
      id: "CMP-0006",
      citizen: "Aarav Sharma",
      aiConfidence: { category: 95, priority: 91 },
      title: "Fallen tree blocking school lane",
      description: "A tree fell during last night's storm and completely blocks the lane to the primary school.",
      category: "Parks & Environment",
      department: "Parks Department",
      location: "School Lane, Ward 5",
      status: "resolved",
      priority: "critical",
      submittedBy: "officer",
      submittedOn: "2026-09-14",
      updatedOn: "2026-09-15",
      timeline: [
        { title: "Complaint submitted", date: "2026-09-14 06:45", state: "done", body: "Received from online citizen portal." },
        { title: "AI analysis completed", date: "2026-09-14 06:47", state: "done", body: "Category: Parks · Severity 9 · Safety risk HIGH." },
        { title: "Assigned to Parks Department", date: "2026-09-14 07:30", state: "done", body: "Emergency crew dispatched." },
        { title: "Lane cleared", date: "2026-09-15 13:10", state: "done", body: "Tree removed; lane reopened." },
        { title: "Resolved", date: "2026-09-15 13:12", state: "done", body: "Citizen notified." }
      ]
    },
    {
      id: "CMP-0007",
      citizen: "Aarav Sharma",
      aiConfidence: { category: 89, priority: 72 },
      title: "Flickering light at bus stop",
      description: "The advertisement light box at the bus stop flickers constantly.",
      category: "Street Lighting",
      department: "Electrical Department",
      location: "Bus Stop 12, Ward 1",
      status: "closed",
      priority: "low",
      submittedBy: "citizen",
      submittedOn: "2026-09-05",
      updatedOn: "2026-09-12",
      timeline: [
        { title: "Complaint submitted", date: "2026-09-05 17:00", state: "done", body: "Received from online citizen portal." },
        { title: "AI analysis completed", date: "2026-09-05 17:02", state: "done", body: "Category: Street Lighting · Severity 3." },
        { title: "Assigned to Electrical Department", date: "2026-09-08 09:00", state: "done", body: "Ballast replaced." },
        { title: "Resolved", date: "2026-09-11 16:20", state: "done", body: "Repair confirmed." },
        { title: "Closed after follow-up", date: "2026-09-12 10:00", state: "done", body: "No further issues reported." }
      ]
    },
    {
      id: "CMP-0008",
      citizen: "Aarav Sharma",
      aiConfidence: { category: 47, priority: null },
      title: "Fake refund request",
      description: "Complaint text matched a known refund-scam template; no verifiable service request found.",
      category: "Other",
      department: "General Administration",
      location: "—",
      status: "rejected",
      priority: null,
      submittedBy: "citizen",
      submittedOn: "2026-09-20",
      updatedOn: "2026-09-20",
      timeline: [
        { title: "Complaint submitted", date: "2026-09-20 22:14", state: "done", body: "Received from online citizen portal." },
        { title: "AI analysis completed", date: "2026-09-20 22:15", state: "done", body: "Category: Other · Low confidence." },
        { title: "Rejected by review", date: "2026-09-20 23:00", state: "rejected", body: "Not a municipal service request. Citizen informed." }
      ]
    },
    {
      id: "CMP-0009",
      citizen: "Aarav Sharma",
      aiConfidence: { category: 41, priority: null },
      title: "Drain overflow near market (repeat)",
      description: "Same drain overflowing again after light rain.",
      category: "Drainage",
      department: "Drainage Department",
      location: "Market Street, Ward 3",
      status: "review_required",
      priority: null,
      submittedBy: "citizen",
      submittedOn: "2026-09-22",
      updatedOn: "2026-09-22",
      timeline: [
        { title: "Complaint submitted", date: "2026-09-22 08:00", state: "done", body: "Auto-linked to CMP-0005 by similarity detection." },
        { title: "Needs manual review", date: "", state: "current", body: "AI confidence below threshold; department assignment pending." }
      ]
    },
    {
      id: "CMP-0010",
      citizen: "Priya Nair",
      aiConfidence: { category: 92, priority: 85 },
      title: "Burst water main on MG Road",
      description: "A water main has burst on MG Road; water is gushing onto the carriageway and the road surface is eroding.",
      category: "Water Supply",
      department: "Water Department",
      location: "MG Road, near Sector 9 crossing",
      status: "in_progress",
      priority: "high",
      submittedBy: "citizen",
      submittedOn: "2026-09-20",
      updatedOn: "2026-09-22",
      timeline: [
        { title: "Complaint submitted", date: "2026-09-20 09:30", state: "done", body: "Received from online citizen portal." },
        { title: "AI analysis completed", date: "2026-09-20 09:32", state: "done", body: "Category: Water Supply · Severity 8 · Safety risk HIGH." },
        { title: "Assigned to Water Department", date: "2026-09-21 08:00", state: "done", body: "Repair crew notified." },
        { title: "Repair in progress", date: "2026-09-22 07:45", state: "done", body: "Valve shut; excavation started." },
        { title: "Awaiting repair completion", date: "", state: "current", body: "" }
      ]
    },
    {
      id: "CMP-0011",
      citizen: "Meera Iyer",
      aiConfidence: { category: 88, priority: 74 },
      title: "Low water pressure in Sector 9",
      description: "Water pressure in the entire sector has been very low for a week; upper floors get almost no supply.",
      category: "Water Supply",
      department: "Water Department",
      location: "Sector 9, Blocks D–F",
      status: "resolved",
      priority: "medium",
      submittedBy: "citizen",
      submittedOn: "2026-09-10",
      updatedOn: "2026-09-14",
      timeline: [
        { title: "Complaint submitted", date: "2026-09-10 11:20", state: "done", body: "Received from online citizen portal." },
        { title: "AI analysis completed", date: "2026-09-10 11:22", state: "done", body: "Category: Water Supply · Severity 5." },
        { title: "Assigned to Water Department", date: "2026-09-11 09:10", state: "done", body: "Booster station inspection ordered." },
        { title: "Booster pump repaired", date: "2026-09-13 16:40", state: "done", body: "Pressure restored to normal levels." },
        { title: "Resolved", date: "2026-09-14 09:00", state: "done", body: "Citizen notified." }
      ]
    },
    {
      id: "CMP-0012",
      citizen: "Dev Patel",
      aiConfidence: { category: 90, priority: 70 },
      title: "Dripping public tap in Community Park",
      description: "The public drinking water tap in the community park keeps dripping; water is being wasted all day.",
      category: "Water Supply",
      department: "Water Department",
      location: "Community Park, Ward 6",
      status: "analyzed",
      priority: "low",
      submittedBy: "citizen",
      submittedOn: "2026-09-21",
      updatedOn: "2026-09-21",
      timeline: [
        { title: "Complaint submitted", date: "2026-09-21 15:05", state: "done", body: "Received from online citizen portal." },
        { title: "AI analysis completed", date: "2026-09-21 15:07", state: "done", body: "Category: Water Supply · Severity 2." },
        { title: "Pending department assignment", date: "", state: "current", body: "" }
      ]
    },
    {
      id: "CMP-0013",
      citizen: "Sana Khan",
      aiConfidence: { category: 44, priority: null },
      title: "Water smells like chemicals in Ward 8",
      description: "Tap water in our building has a strange chemical smell since yesterday; we stopped using it for drinking and cooking.",
      category: "Other",
      department: "Water Department",
      location: "Ward 8, Green Residency",
      status: "review_required",
      priority: null,
      submittedBy: "citizen",
      submittedOn: "2026-09-23",
      updatedOn: "2026-09-23",
      timeline: [
        { title: "Complaint submitted", date: "2026-09-23 08:40", state: "done", body: "Received from online citizen portal." },
        { title: "Needs manual review", date: "", state: "current", body: "AI confidence below threshold; department assignment pending." }
      ]
    },
    {
      id: "CMP-0014",
      citizen: "Priya Nair",
      aiConfidence: { category: 86, priority: 80 },
      title: "Water tanker did not reach the school",
      description: "The scheduled water tanker for the government school did not arrive for the third day; midday meals are affected.",
      category: "Water Supply",
      department: "Water Department",
      location: "Government School, Ward 11",
      status: "under_review",
      priority: "high",
      severity: 7,
      urgency: "HIGH",
      safetyRisk: "MEDIUM",
      affectedPeople: 180,
      problemType: "WATER_SHORTAGE",
      suggestedAction: "Dispatch emergency water tanker and contact contractor.",
      summary: "Government school deprived of scheduled water supply affecting midday meals.",
      submittedBy: "citizen",
      submittedOn: "2026-09-22",
      updatedOn: "2026-09-23",
      timeline: [
        { title: "Complaint submitted", date: "2026-09-22 12:10", state: "done", body: "Received from online citizen portal." },
        { title: "AI analysis completed", date: "2026-09-22 12:12", state: "done", body: "Category: Water Supply · Severity 7 · Safety risk MEDIUM." },
        { title: "Under officer review", date: "", state: "current", body: "" }
      ]
    },
    {
      id: "CMP-0015",
      citizen: "Vikram Malhotra",
      aiConfidence: { category: 94, priority: 92 },
      title: "Traffic light stuck on red at Highway Junction",
      description: "Signal at Highway 42 junction has been stuck on red since 8 AM, causing a 2 km vehicular backup during peak hours.",
      category: "Traffic",
      department: "Traffic Department",
      location: "Highway 42 & Ring Road, Ward 9",
      status: "in_progress",
      priority: "critical",
      severity: 9,
      urgency: "CRITICAL",
      safetyRisk: "HIGH",
      affectedPeople: 450,
      problemType: "SIGNAL_MALFUNCTION",
      suggestedAction: "Deploy manual traffic control officer and dispatch signal maintenance unit.",
      summary: "Major signal controller glitch causing dangerous traffic congestion on arterial highway.",
      submittedBy: "citizen",
      submittedOn: "2026-09-23",
      updatedOn: "2026-09-23",
      timeline: [
        { title: "Complaint submitted", date: "2026-09-23 08:15", state: "done", body: "Received via online portal." },
        { title: "AI analysis completed", date: "2026-09-23 08:16", state: "done", body: "Category: Traffic · Severity 9 · Critical priority derived." },
        { title: "Assigned to Traffic Department", date: "2026-09-23 08:20", state: "done", body: "Routed to Officer M. Haddad." },
        { title: "Field technician dispatched", date: "2026-09-23 08:35", state: "current", body: "Signal controller reset in progress." }
      ]
    },
    {
      id: "CMP-0016",
      citizen: "Rohit Deshmukh",
      aiConfidence: { category: 38, priority: null },
      title: "Unclear obstruction reported near underpass",
      description: "Something large is blocking the passage near the railway underpass, drivers are reversing in panic.",
      category: "Other",
      department: "Traffic Department",
      location: "Railway Underpass, Ward 6",
      status: "review_required",
      priority: null,
      severity: 6,
      urgency: "HIGH",
      safetyRisk: "MEDIUM",
      affectedPeople: 80,
      problemType: "ROAD_HAZARD",
      suggestedAction: "Conduct emergency on-site inspection and clear vehicle pathway.",
      summary: "Uncertain obstacle reported causing traffic disruption; low AI certainty.",
      submittedBy: "citizen",
      submittedOn: "2026-09-23",
      updatedOn: "2026-09-23",
      timeline: [
        { title: "Complaint submitted", date: "2026-09-23 14:05", state: "done", body: "Received from mobile web portal." },
        { title: "Needs manual review", date: "", state: "current", body: "AI category confidence only 38% — routed to Super Admin Review queue." }
      ]
    },
    {
      id: "CMP-0017",
      citizen: "Ananya Sen",
      aiConfidence: { category: 96, priority: 93 },
      title: "Hazardous waste dumped beside clinic bins",
      description: "Open medical waste and syringes found scattered around public bins near the urban health post.",
      category: "Waste Management",
      department: "Waste Department",
      location: "Urban Health Post, Ward 2",
      status: "assigned",
      priority: "critical",
      severity: 9,
      urgency: "CRITICAL",
      safetyRisk: "HIGH",
      affectedPeople: 300,
      problemType: "HAZARDOUS_WASTE",
      suggestedAction: "Deploy biohazard containment team and issue fine notice.",
      summary: "Unregulated clinical waste disposal creating severe public safety and health hazard.",
      submittedBy: "officer",
      submittedOn: "2026-09-22",
      updatedOn: "2026-09-23",
      timeline: [
        { title: "Complaint submitted", date: "2026-09-22 17:30", state: "done", body: "Intake from municipal sanitary inspector." },
        { title: "AI analysis completed", date: "2026-09-22 17:32", state: "done", body: "Category: Waste Management · Severity 9 · High Safety Risk." },
        { title: "Assigned to Sanitation Team", date: "2026-09-23 07:00", state: "current", body: "Special sanitation crew notified for biohazard clearance." }
      ]
    },
    {
      id: "CMP-0018",
      citizen: "Sunita Roy",
      aiConfidence: { category: 91, priority: 82 },
      title: "Caved-in asphalt on bus corridor",
      description: "The dedicated bus lane has an asphalt subsidence measuring 2 meters across; city buses are swerving into oncoming lanes.",
      category: "Roads & Infrastructure",
      department: "Roads Department",
      location: "BRT Corridor, Ward 8",
      status: "in_progress",
      priority: "high",
      severity: 8,
      urgency: "HIGH",
      safetyRisk: "HIGH",
      affectedPeople: 600,
      problemType: "ROAD_SUBSIDENCE",
      suggestedAction: "Cordon off bus lane and schedule emergency asphalt milling and paving.",
      summary: "Significant asphalt collapse on public transit corridor creating collision hazard.",
      submittedBy: "citizen",
      submittedOn: "2026-09-21",
      updatedOn: "2026-09-23",
      timeline: [
        { title: "Complaint submitted", date: "2026-09-21 09:10", state: "done", body: "Received via online portal." },
        { title: "AI analysis completed", date: "2026-09-21 09:12", state: "done", body: "Category: Roads · Priority High." },
        { title: "Assigned to Roads Department", date: "2026-09-21 11:00", state: "done", body: "Road Maintenance Crew 3 assigned." },
        { title: "Barricades installed", date: "2026-09-22 14:00", state: "current", body: "Lane closed for emergency repairs." }
      ]
    }
  ];

  var categories = [
    "Roads & Infrastructure", "Water Supply", "Electricity", "Street Lighting",
    "Waste Management", "Drainage", "Traffic", "Public Safety", "Parks & Environment", "Other"
  ];

  var departments = [
    "Roads Department", "Water Department", "Electrical Department", "Waste Department",
    "Drainage Department", "Traffic Department", "Public Safety Department",
    "Parks Department", "General Administration"
  ];

  /* Citizen notifications (Aarav Sharma's demo account).
     type drives the icon in the shared renderer (pc.notifications). */
  var notifications = [
    { id: 1, type: "info_request", title: "Additional information required",
      body: "CMP-0004 (Overflowing garbage bins): please describe the bin location or attach a photo so the field team can find it.",
      time: "35 min ago", unread: true, link: "citizen-complaint-detail.html?id=CMP-0004" },
    { id: 2, type: "status_change", title: "Complaint status changed",
      body: "CMP-0002 (Flickering street light) moved from Under Review to Assigned.",
      time: "2 h ago", unread: true, link: "citizen-complaint-detail.html?id=CMP-0002" },
    { id: 3, type: "submitted", title: "Complaint successfully submitted",
      body: "We received CMP-0009. AI analysis is running — you will be notified when it is routed.",
      time: "5 h ago", unread: true, link: "citizen-complaint-detail.html?id=CMP-0009" },
    { id: 4, type: "in_progress", title: "Work has started",
      body: "CMP-0005 (Recurring pothole) is now In Progress with the Roads Department.",
      time: "Yesterday", unread: false, link: "citizen-complaint-detail.html?id=CMP-0005" },
    { id: 5, type: "assigned", title: "Complaint assigned to department",
      body: "CMP-0001 (Pothole on Main Road) was assigned to the Roads Department.",
      time: "2 days ago", unread: false, link: "citizen-complaint-detail.html?id=CMP-0001" },
    { id: 6, type: "resolved", title: "Complaint resolved",
      body: "CMP-0006 (Broken water meter) has been resolved. See the resolution details and photo.",
      time: "3 days ago", unread: false, link: "citizen-complaint-detail.html?id=CMP-0006" },
    { id: 7, type: "closed", title: "Complaint closed",
      body: "CMP-0007 was closed after the resolution period ended. Thank you for your report.",
      time: "6 days ago", unread: false, link: "citizen-complaint-detail.html?id=CMP-0007" },
    { id: 8, type: "summary", title: "Weekly summary ready",
      body: "You filed 3 complaints this week; 2 are resolved and 1 is in progress.",
      time: "1 week ago", unread: false }
  ];

  /* Pristine copies for the demo "Restore notifications" control. */
  var seedCitizenNotifications = JSON.parse(JSON.stringify(notifications));

  /* Department users (managed by the Super Admin) */
  var departmentUsers = [
    { id: "U-001", name: "R. Menon", email: "r.menon@waterdept.example.com", role: "Department Officer",
      department: "Water Department", status: "active", complaints: 6, lastActive: "23 Sep 2026" },
    { id: "U-002", name: "J. Okafor", email: "j.okafor@roadsdept.example.com", role: "Department Officer",
      department: "Roads Department", status: "active", complaints: 9, lastActive: "23 Sep 2026" },
    { id: "U-003", name: "L. Fernandes", email: "l.fernandes@wastedept.example.com", role: "Department Officer",
      department: "Waste Department", status: "active", complaints: 7, lastActive: "22 Sep 2026" },
    { id: "U-004", name: "T. Abebe", email: "t.abebe@electricaldept.example.com", role: "Department Officer",
      department: "Electrical Department", status: "active", complaints: 5, lastActive: "21 Sep 2026" },
    { id: "U-005", name: "K. Das", email: "k.das@drainagedept.example.com", role: "Department Officer",
      department: "Drainage Department", status: "suspended", complaints: 4, lastActive: "12 Sep 2026" },
    { id: "U-006", name: "M. Haddad", email: "m.haddad@trafficdept.example.com", role: "Department Officer",
      department: "Traffic Department", status: "active", complaints: 2, lastActive: "20 Sep 2026" },
    { id: "U-007", name: "P. Okoye", email: "p.okoye@publicsafety.example.com", role: "Department Officer",
      department: "Public Safety Department", status: "invited", complaints: 0, lastActive: "—" },
    { id: "U-008", name: "A. Rossi", email: "a.rossi@parksdept.example.com", role: "Department Officer",
      department: "Parks Department", status: "active", complaints: 3, lastActive: "19 Sep 2026" }
  ];

  /* Admin notifications (targets exist in the seeded app_data.complaints) */
  var adminNotifications = [
    { id: 1, type: "review", title: "New complaint requiring review",
      body: "CMP-0003 (Streetlight outage, Sector 4 market lane) is waiting in the review queue.",
      time: "20 min ago", unread: true, link: "admin-complaint-detail.html?id=CMP-0003" },
    { id: 2, type: "low_confidence", title: "Low-confidence AI classification",
      body: "CMP-0007 (Unmarked speed breaker) was rejected after field verification. A record note is needed.",
      time: "20 min ago", unread: true, link: "admin-complaint-detail.html?id=CMP-0007" },
    { id: 3, type: "backlog", title: "Department complaint backlog",
      body: "Drainage Department has an unresolved complaint (CMP-0005) older than 48 hours.",
      time: "1 h ago", unread: true, link: "admin-departments.html" },
    { id: 4, type: "account", title: "New officer onboarded",
      body: "P. Iyer has joined the Electrical Department as Lines Supervisor.",
      time: "2 h ago", unread: false, link: "admin-users.html" },
    { id: 5, type: "summary", title: "Weekly report ready",
      body: "System-wide complaint statistics for last week are available in Analytics.",
      time: "Yesterday", unread: false, link: "admin-analytics.html" }
  ];

  var seedAdminNotifications = JSON.parse(JSON.stringify(adminNotifications));

  /* Officer notifications (Water Department account) */
  var officerNotifications = [
    { id: 1, type: "new_assigned", title: "New complaint assigned",
      body: "CMP-0006 (Dripping public tap, Model Colony) completed AI analysis and entered your queue.",
      time: "12 min ago", unread: true, link: "officer-complaint-detail.html?id=CMP-0006" },
    { id: 2, type: "status", title: "Complaint resolved",
      body: "CMP-0002 (Pipeline leak at Model Colony gate 2) was marked RESOLVED after the joint replacement.",
      time: "2 h ago", unread: true, link: "officer-complaint-detail.html?id=CMP-0002" },
    { id: 3, type: "review", title: "Acknowledgement pending",
      body: "CMP-0006 is waiting for your review — accept the AI classification or update it.",
      time: "Yesterday", unread: true, link: "officer-complaint-detail.html?id=CMP-0006" },
    { id: 4, type: "admin_update", title: "Complaint reviewed by admin",
      body: "A Super Admin reviewed the resolution recorded on CMP-0002 (Pipeline leak, Model Colony).",
      time: "Yesterday", unread: false, link: "officer-complaint-detail.html?id=CMP-0002" },
    { id: 5, type: "comment", title: "Citizen added a comment",
      body: "Priya Nair commented on CMP-0002: \"Water supply is normal again and the footpath has been re-laid.\"",
      time: "2 days ago", unread: false, link: "officer-complaint-detail.html?id=CMP-0002" }
  ];

  var seedOfficerNotifications = JSON.parse(JSON.stringify(officerNotifications));

  /* Demo accounts (no real authentication) */
  var accounts = {
    citizen: {
      name: "Aarav Sharma",
      email: "aarav.sharma@example.com",
      mobile: "9876543210",
      password: "Demo@1234"
    },
    officer: {
      name: "R. Menon",
      role: "Department Officer",
      designation: "Assistant Engineer",
      department: "Water Department",
      employeeId: "WD-AE-2214",
      email: "r.menon@waterdept.example.com",
      mobile: "9812345678",
      password: "Officer@123"
    },
    admin: {
      name: "S. Verma",
      role: "Super Admin",
      designation: "System Administrator",
      department: "All Departments",
      employeeId: "GA-SA-0001",
      email: "s.verma@portal.example.com",
      mobile: "9900112233",
      password: "Admin@123"
    }
  };

  /* Dashboard aggregate (sample values for UI demonstration) */
  var stats = {
    total: 248, inProgress: 37, resolved: 164, critical: 6,
    byStatus: [
      { status: "submitted", count: 18 }, { status: "analyzed", count: 11 },
      { status: "assigned", count: 9 }, { status: "under_review", count: 5 },
      { status: "in_progress", count: 37 }, { status: "resolved", count: 164 },
      { status: "closed", count: 0 }, { status: "rejected", count: 3 },
      { status: "review_required", count: 1 }
    ],
    byCategory: [
      { name: "Roads & Infrastructure", count: 61 }, { name: "Waste Management", count: 47 },
      { name: "Water Supply", count: 39 }, { name: "Street Lighting", count: 31 },
      { name: "Drainage", count: 26 }, { name: "Electricity", count: 18 },
      { name: "Public Safety", count: 12 }, { name: "Parks & Environment", count: 8 },
      { name: "Traffic", count: 4 }, { name: "Other", count: 2 }
    ]
  };

  /* v3: notification seeds remapped to complaints that exist in the live
     app_data dataset (CMP-0001..0009); older persisted copies are ignored. */
  var STORAGE_KEY = "pc_portal_data_v3";

  function saveToStorage() {
    try {
      localStorage.setItem(STORAGE_KEY, JSON.stringify({
        complaints: complaints,
        departmentUsers: departmentUsers,
        notifications: notifications,
        officerNotifications: officerNotifications,
        adminNotifications: adminNotifications
      }));
    } catch (e) { /* private browsing */ }
  }

  function loadFromStorage() {
    try {
      var raw = localStorage.getItem(STORAGE_KEY);
      if (raw) {
        var parsed = JSON.parse(raw);
        if (parsed.complaints && Array.isArray(parsed.complaints)) {
          complaints = parsed.complaints;
        }
        if (parsed.departmentUsers && Array.isArray(parsed.departmentUsers)) {
          departmentUsers = parsed.departmentUsers;
        }
        if (parsed.notifications && Array.isArray(parsed.notifications)) {
          notifications.length = 0;
          parsed.notifications.forEach(function (n) { notifications.push(n); });
        }
        if (parsed.officerNotifications && Array.isArray(parsed.officerNotifications)) {
          officerNotifications.length = 0;
          parsed.officerNotifications.forEach(function (n) { officerNotifications.push(n); });
        }
        if (parsed.adminNotifications && Array.isArray(parsed.adminNotifications)) {
          adminNotifications.length = 0;
          parsed.adminNotifications.forEach(function (n) { adminNotifications.push(n); });
        }
      }
    } catch (e) { /* ignore parse error */ }
  }

  loadFromStorage();

  var api = {
    complaints: complaints,
    categories: categories,
    departments: departments,
    notifications: notifications,
    officerNotifications: officerNotifications,
    adminNotifications: adminNotifications,
    departmentUsers: departmentUsers,
    accounts: accounts,
    stats: stats,

    save: function () {
      api.complaints = complaints;
      api.departmentUsers = departmentUsers;
      api.adminNotifications = adminNotifications;
      saveToStorage();
    },

    updateComplaint: function (id, updates) {
      var c = complaints.find(function (item) { return item.id === id; });
      if (c) {
        Object.assign(c, updates);
        c.updatedOn = new Date().toISOString().slice(0, 10);
        api.save();
      }
      return c;
    },

    addUser: function (user) {
      departmentUsers.unshift(user);
      api.save();
      return user;
    },

    updateUser: function (id, updates) {
      var u = departmentUsers.find(function (item) { return item.id === id; });
      if (u) {
        Object.assign(u, updates);
        api.save();
      }
      return u;
    },

    resetData: function () {
      try { localStorage.removeItem(STORAGE_KEY); } catch (e) {}
      window.location.reload();
    },

    /* Demo control: restore the pristine notification samples (read flags included). */
    resetNotifications: function () {
      notifications.length = 0;
      seedCitizenNotifications.forEach(function (n) { notifications.push(JSON.parse(JSON.stringify(n))); });
      officerNotifications.length = 0;
      seedOfficerNotifications.forEach(function (n) { officerNotifications.push(JSON.parse(JSON.stringify(n))); });
      adminNotifications.length = 0;
      seedAdminNotifications.forEach(function (n) { adminNotifications.push(JSON.parse(JSON.stringify(n))); });
      api.save();
      return true;
    }
  };

  return api;
})();
