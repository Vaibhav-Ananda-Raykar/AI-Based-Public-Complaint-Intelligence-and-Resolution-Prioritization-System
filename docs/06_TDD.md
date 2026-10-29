# 06 — TEST DESIGN DOCUMENT

> **Current-state note — 2026-10-10.** The test cases below define the intended coverage and remain
> the reference for manual/demo verification. Two implementation details in this document are out of
> date: the test *runtime* is no longer "plain-Java `main()` smoke tests only" — the original suites
> still exist in `test/`, and the REST backend now has a Spring/JUnit suite
> (`backend/src/test/java/**`, run with `mvn test` → **70 tests, 0 failures, 0 errors**: context/health
> checks, the auth + password-reset logic, the officer department scope, and the web-layer contract
> checks for 400/404/502/503 — the service layer is mocked, so the suite needs no MySQL; the
> **9 documented demo logins are verified by hand against the live stack**, not by this suite); and storage is MySQL rather
> than the local JSON file, so TC cases phrased around `data/complaints.json` map to the
> `app_data.complaints` table. Live end-to-end runs are recorded in
> `../FINAL_INTEGRATION_TEST_REPORT.md` and `../docs/09_MULTILINGUAL.md`.

## AI-Based Public Complaint Intelligence and Resolution Prioritization System

**Document:** Test Design Document
**File:** `06_TDD.md`
**Language:** Java
**GUI:** Java Swing
**AI:** Online AI API through `AIProvider`
**Storage:** Local JSON
**Testing Goal:** Verify correctness, reliability, AI integration, OOP behavior, and user-facing functionality

---

# 1. Purpose

This document defines how the project will be tested.

Testing must verify that:

* The application starts correctly.
* Complaint input is validated.
* Complaint objects are created correctly.
* AI analysis works when the AI service is available.
* AI responses are validated before use.
* Priority calculation is correct.
* Complaint data is saved and loaded correctly.
* Search and filtering work.
* Potentially related complaints are detected correctly.
* The Swing GUI remains responsive during AI requests.
* Errors do not crash the application.
* The project works with the mock AI provider.
* OOP components interact correctly.

Testing should remain lightweight and practical.

The project does not require a large enterprise testing infrastructure.

---

# 2. Testing Philosophy

Use the following order:

```text
Unit Testing
      ↓
Integration Testing
      ↓
GUI Testing
      ↓
AI Failure Testing
      ↓
End-to-End Testing
      ↓
Final Acceptance Testing
```

Testing should focus first on the highest-risk components:

1. AI response parsing
2. Priority calculation
3. File storage
4. Complaint validation
5. AI/network failure handling
6. Main complaint workflow
7. GUI behavior

---

# 3. Test Environment

Recommended environment:

```text
Operating System:
Windows / Linux / macOS

Java:
Supported project JDK version

GUI:
Java Swing

Storage:
Local JSON file

Network:
Required only for online AI tests

AI:
OnlineAIProvider or MockAIProvider
```

The project must remain testable with `MockAIProvider` even when the internet or API is unavailable.

---

# 4. Testing Types

The project should use:

### 4.1 Unit Testing

Tests individual classes or methods.

Examples:

* ComplaintValidator
* RuleBasedPriority
* AIResponseParser
* SimilarityDetector

### 4.2 Integration Testing

Tests communication between multiple components.

Examples:

```text
AIAnalyzer
+
AIProvider
+
AIResponseParser
```

or:

```text
ComplaintManager
+
PriorityStrategy
+
FileManager
```

### 4.3 GUI Testing

Verify:

* Buttons
* Forms
* Labels
* Tables
* Search
* Filters
* Error dialogs
* Analysis display

### 4.4 End-to-End Testing

Test the complete flow:

```text
Enter complaint
      ↓
Analyze
      ↓
AI result
      ↓
Priority
      ↓
Save
      ↓
History
      ↓
Search/filter
```

### 4.5 Failure Testing

Test what happens when:

* AI is unavailable
* API key is invalid
* JSON is invalid
* File cannot be written
* User enters invalid input
* Network request times out

---

# 5. Test Case Format

Every test case should contain:

```text
Test ID
Test Name
Objective
Preconditions
Input
Expected Result
Actual Result
Status
```

Example:

```text
Test ID: TC-001
Test Name: Valid Complaint Submission

Objective:
Verify that a valid complaint can be entered.

Input:
"There is a large pothole near the main gate."

Expected Result:
Complaint is accepted and an object is created.

Status:
PASS / FAIL
```

---

# 6. Complaint Validation Tests

## TC-001 — Valid Complaint

**Input:**

```text
There is a large pothole near the college gate.
```

**Expected:**

* Input accepted.
* Complaint object created.

---

## TC-002 — Empty Complaint

**Input:**

```text
```

**Expected:**

* Input rejected.
* Clear validation message displayed.
* No complaint object created.

---

## TC-003 — Whitespace-Only Complaint

**Input:**

```text
"       "
```

**Expected:**

* Input rejected.

---

## TC-004 — Complaint Too Short

**Input:**

```text
"Problem"
```

**Expected:**

* Input rejected if minimum-length validation is enabled.

---

## TC-005 — Complaint Too Long

Input exceeds the configured maximum length.

**Expected:**

* Input rejected.
* User receives a clear message.

---

## TC-006 — Valid Boundary Length

Input is exactly at the configured maximum.

**Expected:**

* Input accepted.

---

# 7. Complaint Object Tests

## TC-007 — Complaint ID

Create a new complaint.

**Expected:**

* Unique ID generated.
* ID is not empty.

---

## TC-008 — Complaint Description

Create a complaint with a valid description.

**Expected:**

```text
getDescription()
```

returns the original validated description.

---

## TC-009 — Encapsulation

Attempt to set invalid severity.

Example:

```text
severity = 15
```

**Expected:**

* Invalid value rejected.
* Object remains in a valid state.

---

# 8. AI Response Parser Tests

These are high-priority tests because AI output cannot be assumed to be correct.

---

## TC-010 — Valid AI JSON

Input:

```json
{
  "category": "ROAD",
  "problem_type": "POTHOLE",
  "location": "College Gate",
  "severity": 8,
  "urgency": "HIGH",
  "safety_risk": "HIGH",
  "affected_people": 50,
  "department": "ROAD_DEPARTMENT",
  "summary": "Large pothole near the college gate.",
  "suggested_action": "Inspect and repair the pothole."
}
```

**Expected:**

* JSON parsed successfully.
* `AIAnalysisResult` created.

---

## TC-011 — Missing Field

Remove:

```text
severity
```

**Expected:**

* Response rejected.
* `AIResponseException` or equivalent error generated.

---

## TC-012 — Invalid Severity

Use:

```json
"severity": 15
```

**Expected:**

* Response rejected.

---

## TC-013 — Invalid Severity Type

Use:

```json
"severity": "HIGH"
```

**Expected:**

* Response rejected.

---

## TC-014 — Invalid Category

Use:

```json
"category": "FOOD"
```

**Expected:**

* Response rejected or safely normalized to `OTHER` according to implementation.
* Behavior must be consistent with the documented validation policy.

---

## TC-015 — Invalid Urgency

Use:

```json
"urgency": "VERY_HIGH"
```

**Expected:**

* Response rejected.

---

## TC-016 — Invalid Safety Risk

Use:

```json
"safety_risk": "EXTREME"
```

**Expected:**

* Response rejected.

---

## TC-017 — Malformed JSON

Input:

```text
{ category: ROAD
```

**Expected:**

* Parser reports invalid response.
* Application does not crash.

---

## TC-018 — Empty AI Response

Input:

```text
```

**Expected:**

* Response rejected.
* User receives an understandable error.

---

# 9. AI Provider Tests

## TC-019 — Successful AI Request

**Preconditions:**

* Valid API configuration.
* Internet available.

**Expected:**

* Request sent.
* Response received.
* Valid analysis returned.

---

## TC-020 — Missing API Key

**Preconditions:**

* API key unavailable.

**Expected:**

* Clear configuration error.
* No application crash.

---

## TC-021 — Invalid API Key

**Expected:**

* API error handled.
* User receives a useful message.
* Application remains usable.

---

## TC-022 — No Internet

Disable network.

**Expected:**

* AI request fails gracefully.
* GUI remains functional.

---

## TC-023 — API Timeout

Simulate or configure a timeout.

**Expected:**

* Timeout handled.
* User receives an error.
* Application does not freeze permanently.

---

## TC-024 — API Rate Limit

Simulate a provider rate-limit response.

**Expected:**

* Application displays a meaningful error.
* No invalid complaint is stored.

---

# 10. Mock AI Provider Tests

## TC-025 — Mock Provider

Configure:

```text
AIProvider = MockAIProvider
```

**Expected:**

* Complaint analysis completes without internet.
* Structured result is returned.

---

## TC-026 — Mock Provider Invalid Response

Configure the mock provider to return malformed JSON.

**Expected:**

* Parser rejects it.
* Error is handled correctly.

This test verifies that parser validation does not depend on the online provider.

---

# 11. Priority Calculation Tests

The priority calculation must be deterministic.

Use known inputs and verify the expected output.

---

## TC-027 — Low Priority

Use low values for:

```text
Severity
Safety Risk
Urgency
Affected People
Relations
```

**Expected:**

```text
Score within LOW range
```

---

## TC-028 — Medium Priority

Use moderate values.

**Expected:**

```text
Score within MEDIUM range
```

---

## TC-029 — High Priority

Use high values.

**Expected:**

```text
Score within HIGH range
```

---

## TC-030 — Critical Priority

Use maximum/highest valid inputs.

**Expected:**

```text
Score within 90–100
Priority = CRITICAL
```

---

# 12. Priority Boundary Tests

The boundaries must be tested explicitly.

## TC-031

Score:

```text
39
```

Expected:

```text
LOW
```

## TC-032

Score:

```text
40
```

Expected:

```text
MEDIUM
```

## TC-033

Score:

```text
69
```

Expected:

```text
MEDIUM
```

## TC-034

Score:

```text
70
```

Expected:

```text
HIGH
```

## TC-035

Score:

```text
89
```

Expected:

```text
HIGH
```

## TC-036

Score:

```text
90
```

Expected:

```text
CRITICAL
```

---

# 13. Priority Range Test

For every valid input combination:

```text
0 <= score <= 100
```

must remain true.

No valid input should produce:

```text
score < 0
```

or:

```text
score > 100
```

---

# 14. Priority Explainability Test

For a calculated result, the application should be able to show the major factors used.

Example:

```text
Priority Score: 78

Factors:
Severity: High
Safety Risk: High
Urgency: High
Affected People: 50
```

This makes the result explainable.

The system should not display only:

```text
Priority = 78
```

without enough context to understand how it was obtained.

---

# 15. File Storage Tests

## TC-037 — Save Complaint

Create a valid complaint.

**Expected:**

* Complaint saved to JSON.
* File exists.

---

## TC-038 — Load Complaint

Save a complaint, restart application, load data.

**Expected:**

* Complaint appears in history.
* Important fields are preserved.

---

## TC-039 — Multiple Complaints

Save several complaints.

**Expected:**

* All valid complaints are retained.

---

## TC-040 — Empty Storage

Start application with no existing complaint file.

**Expected:**

* Application starts normally.
* Empty complaint list is used.

---

## TC-041 — Corrupt JSON File

Modify the JSON storage file so it is invalid.

**Expected:**

* Application does not crash.
* Error is handled.
* User receives a clear message.

---

## TC-042 — File Write Failure

Simulate an unwritable storage location.

**Expected:**

* `StorageException` or equivalent error.
* User receives an understandable message.

---

# 16. Search Tests

## TC-043 — Search Existing Complaint

Search for a word that exists.

**Expected:**

* Matching complaints displayed.

---

## TC-044 — Search Nonexistent Complaint

Search for text that does not exist.

**Expected:**

```text
No matching complaints found.
```

---

## TC-045 — Case-Insensitive Search

Search:

```text
POTHOLE
```

when stored text contains:

```text
pothole
```

**Expected:**

* Match found if search is designed to be case-insensitive.

---

# 17. Filter Tests

Test filtering by:

```text
Category
Priority
Urgency
Status
```

Example:

```text
Category = ROAD
```

Expected:

* Only road complaints are shown.

---

# 18. Stream API Tests

Where streams are used for filtering/counting, verify that:

* Correct number of results is returned.
* No unrelated complaint appears.
* Empty results are handled correctly.

Example:

```text
5 complaints
2 ROAD complaints

Expected:
Road filter returns 2 complaints.
```

---

# 19. Similarity Detection Tests

The system should identify potentially related complaints.

---

## TC-046 — Similar Complaints

Complaint A:

```text
Large pothole near college gate.
```

Complaint B:

```text
Deep pothole outside the college entrance.
```

**Expected:**

* System may identify them as potentially related.

---

## TC-047 — Clearly Different Complaints

Complaint A:

```text
Garbage is accumulating near hostel.
```

Complaint B:

```text
Streetlight is broken near library.
```

**Expected:**

* Low/no similarity.

---

## TC-048 — Similarity Wording Variation

Complaint A:

```text
Water pipe leaking beside hostel.
```

Complaint B:

```text
There is a water leakage near the hostel building.
```

**Expected:**

* Potential relationship may be detected.

---

# 20. Similarity Safety Rule

The UI should use language such as:

```text
Potentially related complaints
```

not:

```text
Confirmed duplicate
```

unless the implementation has a sufficiently reliable duplicate-detection method.

This prevents the application from presenting an uncertain algorithmic result as fact.

---

# 21. GUI Tests

## TC-049 — Application Startup

Launch the application.

**Expected:**

* Main window opens.
* No exception.
* Main controls are visible.

---

## TC-050 — Complaint Form

Verify:

* Description field exists.
* Analyze button exists.
* Clear button exists.
* Appropriate labels are visible.

---

## TC-051 — Submit Empty Complaint

Click Analyze with empty input.

**Expected:**

* Validation message.
* No AI request.

This is important because invalid input should not consume AI requests.

---

## TC-052 — Successful Analysis

Enter valid complaint and click Analyze.

**Expected:**

* Progress indicator appears.
* AI runs in background.
* Result appears after completion.

---

# 22. GUI Responsiveness Test

During AI analysis:

```text
User clicks Analyze
        ↓
AI request running
```

The GUI should remain responsive.

Verify that:

* Window can still repaint.
* Progress indicator works.
* Application does not appear frozen.
* User can interact with appropriate controls.

The application should use `SwingWorker` or another appropriate background mechanism.

---

# 23. Duplicate Submission Protection

While analysis is running:

```text
Analyze button
```

should be disabled or otherwise protected against accidental repeated requests.

Expected:

* Only the intended request is processed.

---

# 24. History Tests

After saving complaints:

* History displays records.
* Correct category is displayed.
* Correct priority is displayed.
* Search works.
* Filters work.
* Selecting a complaint shows details.

---

# 25. Dashboard Tests

Verify basic statistics.

Example dataset:

```text
10 total complaints
4 ROAD
3 WATER
2 WASTE
1 ELECTRICITY
```

Expected:

```text
Total = 10
ROAD = 4
WATER = 3
WASTE = 2
ELECTRICITY = 1
```

Dashboard values must match the underlying complaint collection.

---

# 26. End-to-End Test

## TC-053 — Complete Complaint Workflow

### Step 1

Launch application.

### Step 2

Enter:

```text
There is a huge pothole near the college gate and two bikes
almost crashed yesterday.
```

### Step 3

Click Analyze.

### Step 4

AI returns structured analysis.

### Step 5

Java validates the response.

### Step 6

Priority is calculated.

### Step 7

Result is displayed.

### Step 8

Complaint is saved.

### Step 9

Open history.

### Step 10

Search for:

```text
pothole
```

### Expected:

* Complaint appears.
* Analysis is preserved.
* Priority is preserved.
* Search finds the complaint.
* No application crash occurs.

---

# 27. Error Recovery Tests

After an AI failure:

```text
AI unavailable
```

the user should be able to:

```text
Retry
Edit complaint
Cancel
Continue using history
```

The exact options depend on the final GUI.

The application must not require a restart after a recoverable AI error.

---

# 28. OOP Tests

Testing should also verify that the intended OOP structure is actually functioning.

### Test:

```text
AIProvider provider =
    new MockAIProvider();
```

Expected:

* AIAnalyzer can use the provider.

Then:

```text
AIProvider provider =
    new OnlineAIProvider();
```

Expected:

* AIAnalyzer can work through the same interface.

This demonstrates polymorphism.

---

# 29. Priority Strategy Polymorphism Test

Create:

```text
PriorityStrategy strategy =
    new RuleBasedPriority();
```

Pass the strategy to the manager.

Expected:

* ComplaintManager works through the interface rather than depending on the concrete class.

---

# 30. Exception Handling Test

Force an error at each major boundary:

```text
Invalid user input
AI failure
Invalid JSON
File failure
```

Expected:

* Correct exception/error path executes.
* Application remains stable.

---

# 31. Regression Testing

Whenever code is modified, rerun at least:

```text
Complaint validation
AI parsing
Priority calculation
Storage
Search
GUI analysis
End-to-end workflow
```

Do not assume that a small code change cannot affect another module.

---

# 32. Test Data

Use simple representative complaints.

### Road

```text
There is a large pothole near the college gate.
```

### Water

```text
A water pipe has been leaking near the hostel for two days.
```

### Waste

```text
Garbage has accumulated near the campus entrance.
```

### Electricity

```text
The streetlight near the library is not working.
```

### Drainage

```text
The drain is blocked and water collects on the road after rain.
```

### Traffic

```text
The traffic signal near the main crossing is not functioning.
```

### Public Safety

```text
An exposed electrical wire is hanging close to a pedestrian path.
```

---

# 33. Test Data Rules

Test data should:

* Represent different categories.
* Include short and long descriptions.
* Include clear and ambiguous descriptions.
* Include high- and low-risk situations.
* Include invalid values for parser tests.
* Avoid unnecessary real personal information.
* Avoid real sensitive personal information.

---

# 34. Performance Tests

The project is lightweight, so extensive performance benchmarking is unnecessary.

Basic checks are sufficient.

Verify:

* GUI starts within a reasonable time.
* Local history loads without obvious delay.
* Search/filter responds quickly for the intended dataset size.
* AI request does not freeze the GUI.
* Application does not consume excessive memory during normal use.

Network latency should not be treated as application processing time.

---

# 35. Security Tests

Verify:

* API key is not present in source code.
* API key is not displayed in GUI.
* API key is not stored in complaint JSON.
* HTTPS is used for online AI communication.
* Invalid AI output cannot directly bypass Java validation.
* User input cannot directly execute Java code.
* Malformed JSON does not crash the application.

---

# 36. Acceptance Test Checklist

The project is ready for demonstration when all critical tests pass.

### Core Functionality

* [ ] Application launches.
* [ ] Complaint can be entered.
* [ ] Invalid input is rejected.
* [ ] Complaint object is created.
* [ ] AI analysis works.
* [ ] AI result is structured.
* [ ] AI result is validated.
* [ ] Priority is calculated.
* [ ] Complaint can be saved.
* [ ] Complaint can be loaded.
* [ ] History works.
* [ ] Search works.
* [ ] Filters work.
* [ ] Dashboard works.

### AI

* [ ] Online AI provider works.
* [ ] Mock provider works.
* [ ] Missing API key handled.
* [ ] Invalid API key handled.
* [ ] No internet handled.
* [ ] Timeout handled.
* [ ] Invalid JSON handled.
* [ ] Invalid AI values handled.

### OOP

* [ ] Encapsulation implemented.
* [ ] Inheritance used meaningfully.
* [ ] Abstraction used.
* [ ] Interfaces used.
* [ ] Polymorphism demonstrated.
* [ ] Exception handling implemented.
* [ ] Multithreading implemented.
* [ ] Collections used.
* [ ] File I/O implemented.
* [ ] Swing implemented.
* [ ] Event handling implemented.
* [ ] Lambda expressions used.
* [ ] Stream API used.

### Quality

* [ ] No API key committed.
* [ ] No unnecessary framework added.
* [ ] No unnecessary database added.
* [ ] No unnecessary ML model added.
* [ ] GUI remains responsive.
* [ ] Errors do not crash the application.
* [ ] No knowingly false claims about AI or priority.
* [ ] Code remains understandable.

---

# 37. Minimum Required Test Set

If time is limited, the minimum tests are:

```text
1. Valid complaint
2. Empty complaint
3. Invalid severity
4. Valid AI JSON
5. Invalid AI JSON
6. Missing AI field
7. No API key
8. No internet
9. Priority calculation
10. Priority boundary
11. Save complaint
12. Load complaint
13. Search
14. Filter
15. Similar complaint
16. GUI responsiveness
17. Mock AI provider
18. Complete end-to-end workflow
```

These tests must pass before final submission.

---

# 38. Defect Severity

Use simple severity levels.

### Critical

Application cannot start or major functionality is unusable.

### High

Core feature fails.

Examples:

* AI analysis completely fails.
* Data cannot be saved.
* Application crashes during normal use.

### Medium

Important feature partially fails.

Examples:

* Search produces incorrect results.
* Dashboard count is wrong.

### Low

Minor UI or presentation issue.

Examples:

* Alignment issue.
* Minor wording problem.

---

# 39. Bug Reporting Format

Use:

```text
Bug ID:
Title:
Severity:
Steps to Reproduce:
Expected Result:
Actual Result:
Environment:
Possible Cause:
Status:
```

Example:

```text
Bug ID: BUG-001
Title: GUI freezes during AI analysis
Severity: High

Steps:
1. Enter complaint.
2. Click Analyze.
3. Observe GUI.

Expected:
GUI remains responsive.

Actual:
Window becomes unresponsive.

Status:
Open
```

---

# 40. Final Testing Principle

Testing must verify the actual project rather than merely checking whether the program compiles.

The application is considered successful when:

```text id="z5w7rj"
Valid Input
     ↓
Correct Object
     ↓
Reliable AI Analysis
     ↓
Validated Result
     ↓
Correct Priority
     ↓
Correct Storage
     ↓
Correct Display
```

and when failure produces:

```text id="x0z3pm"
Failure
  ↓
Handled Error
  ↓
Clear User Message
  ↓
Application Continues
```

The most important testing rule is:

> A feature is not complete because it works once. It is complete when its normal behavior and important failure cases have been tested.

End of `06_TDD.md`
