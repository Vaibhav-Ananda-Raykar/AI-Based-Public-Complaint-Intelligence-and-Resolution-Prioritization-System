> Verified 2026-10-10: this directory intentionally holds no runtime file in the delivered
> system — complaints live in MySQL (`app_data.complaints`), and the plain-Java smoke suites
> (12 suites, 431 checks) leave no artifacts here. `data/complaints.json` belongs to the
> original desktop workflow only.

Local complaint storage lives here (data/complaints.json) and is created at runtime
by the storage module. Intentionally empty at setup (docs/02_SRS.md, FR-023).
