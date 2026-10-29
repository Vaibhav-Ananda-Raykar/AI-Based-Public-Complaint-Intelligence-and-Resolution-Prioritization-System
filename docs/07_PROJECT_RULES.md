# 07 — PROJECT RULES

> **Current-state note — 2026-10-10.** These rules are normative and were superseded in two specific
> places by the delivered architecture: **§6 “No database server required”** — the project now
> requires MySQL/MariaDB (`database/schema_setup.sql`, three schemas) as its persistent source of
> truth; and **§7 “The primary GUI should remain a desktop application”** — the primary UI is the
> static web frontend in `frontend/` (28 pages), with a Spring Boot REST backend in `backend/`. Both
> the original Java desktop modules (`src/`, `test/`) and the web application are maintained. Every
> other rule still applies as written — in particular the security rules (never hard-code, commit,
> log or display AI API keys, §15/§33) and the AI rules (deterministic Java-side priority, validated
> untrusted AI output, `MockAIProvider` for offline work). See `08_FINAL_STRUCTURE_AND_WORKFLOW.md`
> for the current architecture and `09_MULTILINGUAL.md` for the UI language layer.

## AI-Based Public Complaint Intelligence and Resolution Prioritization System

**Document:** Project Rules and AI Coding Instructions
**File:** `07_PROJECT_RULES.md`
**Purpose:** Control implementation decisions and prevent unnecessary complexity
**Primary Language:** Java
**GUI:** Java Swing
**Storage:** Local JSON
**AI:** Online AI API through an abstraction layer

---

# 1. PURPOSE OF THIS DOCUMENT

This document contains the hard rules that must be followed when developing this project.

These rules apply to:

* AI coding assistants
* Code editors
* Human developers
* Future modifications
* Refactoring
* Feature additions

The project already has an agreed architecture and requirements.

The coding AI must **modify and extend the existing project according to these documents** rather than redesigning it from scratch.

---

# 2. DOCUMENT AUTHORITY

The project documents are:

```text
01_PRD.md
02_SRS.md
03_SDD.md
04_OOP_DESIGN.md
05_AI_INTEGRATION.md
06_TDD.md
07_PROJECT_RULES.md
README.md
```

When implementing the project:

```text
PRD
 ↓
SRS
 ↓
SDD
 ↓
OOP Design
 ↓
AI Integration
 ↓
Testing
 ↓
Project Rules
```

The coding AI must use all relevant documents together.

Do not implement features based only on one document when another document provides additional constraints.

---

# 3. PRIMARY DEVELOPMENT RULE

The project must remain:

```text
Small
+
Lightweight
+
Understandable
+
Java-focused
+
OOP-focused
+
AI-integrated
+
Practical
```

The project must NOT become an enterprise-scale application.

---

# 4. TECHNOLOGY RULES

## REQUIRED

Use:

```text
Java
Java Swing
Java Collections
Java File I/O
Java HTTP client or lightweight HTTP mechanism
JSON
Online AI API
```

Use a supported modern Java version compatible with the development environment.

---

# 5. TECHNOLOGIES TO AVOID

Do NOT introduce these unless explicitly requested later:

```text
Spring Boot
Spring Framework
React
Angular
Vue
Node.js backend
Python
Django
Flask
MySQL
PostgreSQL
MongoDB
Redis
Docker
Kubernetes
Microservices
Cloud database
Cloud hosting requirement
Custom machine-learning training
Large local language models
GPU-dependent software
Complex authentication systems
Complex GIS systems
```

The absence of these technologies is intentional.

---

# 6. DATABASE RULE

Do not introduce a database.

Use:

```text
Local JSON file
```

for complaint persistence.

Reason:

* Lightweight
* Easy to understand
* Easy to demonstrate
* No database server required
* No installation dependency
* Suitable for the academic project scope

A database may only be introduced if explicitly requested as a future project change.

---

# 7. GUI RULE

Use Java Swing.

The primary GUI should remain a desktop application.

Do not replace Swing with:

```text
React
JavaFX
Web application
Android application
```

unless explicitly requested.

---

# 8. APPLICATION SCOPE

The application is an intelligence and prioritization prototype.

It is NOT intended to become a complete government complaint management platform.

The project should support:

```text
Complaint Submission
AI Analysis
Classification
Priority Calculation
Potential Relation Detection
Local Storage
Search
Filtering
Dashboard
```

---

# 9. FEATURES THAT ARE OUT OF SCOPE

Do NOT add:

```text
Government API integration
Real complaint submission to government departments
Live GPS tracking
Interactive maps
Real-time government status
SMS gateway
Email notification system
Payment system
Citizen authentication
Government employee authentication
Complex role-based access control
Mobile application
Social media integration
Blockchain
Cryptocurrency
Chatbot
Voice assistant
Facial recognition
Image recognition
Video analysis
Custom ML model
Real-time IoT sensors
```

These features can make the project significantly larger without improving its core academic objective.

---

# 10. AI RULE

AI must perform meaningful natural-language analysis.

AI should handle:

```text
Complaint understanding
Classification
Information extraction
Severity estimation
Urgency estimation
Safety-risk assessment
Affected-people estimation when supported
Department suggestion
Summary generation
Suggested action
```

Java should handle:

```text
Validation
Priority calculation
Storage
Search
Filtering
GUI
Application workflow
Error handling
Thread management
```

---

# 11. DO NOT FAKE AI

The project must not claim that ordinary keyword matching is AI.

Incorrect:

```text
if text.contains("pothole")
    category = "ROAD";
```

This can be used as a fallback or supporting rule if necessary, but it must not be presented as the main AI capability.

The project should clearly distinguish:

```text
AI analysis
```

from:

```text
Deterministic Java logic
```

---

# 12. DO NOT MAKE AI RESPONSIBLE FOR EVERYTHING

Do not send every application operation to the AI.

For example:

```text
Search complaints
Filter complaints
Count complaints
Sort complaints
Calculate dashboard totals
Calculate final priority
Save JSON
Load JSON
```

should be performed locally by Java.

AI should be used where language understanding is genuinely useful.

---

# 13. STRUCTURED AI OUTPUT

The AI must return structured JSON.

Required fields:

```text
category
problem_type
location
severity
urgency
safety_risk
affected_people
department
summary
suggested_action
```

Do not build the application around unpredictable free-form AI text.

---

# 14. AI RESPONSE VALIDATION

Never trust an AI response blindly.

Always:

```text
Receive response
     ↓
Parse JSON
     ↓
Validate fields
     ↓
Validate types
     ↓
Validate ranges
     ↓
Create Java object
```

Invalid responses must be rejected or safely handled.

---

# 15. API KEY RULE

Never hard-code an API key.

Never write:

```java
String key = "actual-secret-key";
```

Use environment variables or another secure local configuration mechanism.

Never include real keys in:

```text
Source code
README
Git commits
Screenshots
Documentation
Example code
```

---

# 16. FREE/COST RULE

The project should be capable of being developed and demonstrated with ₹0 software cost where practical.

However:

```text
Never claim an AI provider is permanently free.
Never assume unlimited API usage.
Never assume a free tier will always exist.
```

Provider pricing and limits must be verified at the time of actual implementation.

The `AIProvider` abstraction must make provider replacement possible.

---

# 17. MOCK AI RULE

A mock AI provider should be available.

Example:

```text
MockAIProvider
```

Purpose:

* Development
* Testing
* GUI demonstration
* API failure testing
* Working without internet
* Avoiding unnecessary API usage

The mock provider must be clearly labeled as mock/test behavior.

It must never be represented as real AI analysis.

---

# 18. OOP RULE

OOP concepts must be used naturally.

Required concepts include:

```text
Classes
Objects
Encapsulation
Inheritance
Abstraction
Interfaces
Polymorphism
Exception handling
Multithreading
File I/O
Collections
Swing
Event handling
Lambda expressions
Stream API
```

However:

> Do not create artificial classes simply to demonstrate a syllabus topic.

---

# 19. INHERITANCE RULE

Inheritance must represent a genuine "is-a" relationship.

Potential structure:

```text
Complaint
   ├── RoadComplaint
   ├── WaterComplaint
   ├── WasteComplaint
   └── ElectricityComplaint
```

Do not create ten or twenty subclasses merely because there are ten complaint categories.

If inheritance does not provide meaningful specialized behavior, do not force it.

---

# 20. INTERFACE RULE

The primary interfaces are:

```text
AIProvider
PriorityStrategy
```

Use interfaces because they provide actual abstraction and extensibility.

Do not create interfaces such as:

```text
ComplaintServiceInterface
FileServiceInterface
GUIServiceInterface
ManagerInterface
```

unless a real requirement appears.

---

# 21. POLYMORPHISM RULE

Polymorphism should be demonstrable through meaningful implementations.

Example:

```java
AIProvider provider = new OnlineAIProvider();
```

or:

```java
AIProvider provider = new MockAIProvider();
```

The rest of the application should work through the `AIProvider` abstraction.

Similarly:

```java
PriorityStrategy strategy =
    new RuleBasedPriority();
```

---

# 22. MULTITHREADING RULE

AI/network requests must not freeze the Swing interface.

Use:

```text
SwingWorker
```

or another lightweight appropriate background mechanism.

Do not create a complicated thread-management framework.

---

# 23. GUI THREAD RULE

Swing UI updates must occur safely on the Swing Event Dispatch Thread.

Background operations should not directly manipulate Swing components in unsafe ways.

General structure:

```text
User action
   ↓
Swing event
   ↓
Background operation
   ↓
Result
   ↓
Swing UI update
```

---

# 24. FILE STORAGE RULE

Store complaints locally.

Recommended:

```text
data/complaints.json
```

The storage layer must be isolated inside:

```text
FileManager
```

The GUI must not directly read or write the JSON file.

---

# 25. JSON RULE

JSON must contain only necessary complaint information.

Do not store:

```text
API keys
Authentication tokens
Unnecessary user information
Debug logs
Temporary AI prompts
Large raw API responses
```

unless explicitly required.

---

# 26. PRIVACY RULE

Do not collect unnecessary personal information.

The complaint should be the primary data.

Do not add:

```text
Aadhaar number
Phone number
Home address
Biometric information
Personal identity documents
```

unless explicitly required later.

---

# 27. LOCATION RULE

The application may extract a location from complaint text.

Example:

```text
"near the college gate"
```

can produce:

```text
College Gate
```

Do not automatically access GPS or precise device location.

No map/GPS system is required.

---

# 28. PRIORITY RULE

The final priority score must be calculated by Java.

Current weighting:

```text
Severity          30%
Safety Risk       25%
Urgency           20%
Affected People   15%
Relations         10%
```

Final score:

```text
0–100
```

Priority:

```text
0–39    LOW
40–69   MEDIUM
70–89   HIGH
90–100  CRITICAL
```

These values are application-defined.

Do not present them as official government standards.

---

# 29. PRIORITY EXPLANATION RULE

The application should be able to explain the major factors contributing to the score.

For example:

```text
Priority Score: 78

Severity: High
Safety Risk: High
Urgency: High
Affected People: 50
Potential Relations: Detected
```

The user should not be shown only an unexplained number.

---

# 30. AI ESTIMATE RULE

AI-derived estimates must be treated as estimates.

Examples:

```text
Affected people
Severity
Urgency
Safety risk
```

must not be presented as verified real-world measurements.

Use wording such as:

```text
AI Analysis
Estimated affected people
Suggested department
Suggested action
```

where appropriate.

---

# 31. DEPARTMENT RULE

The suggested department is an application recommendation.

Do not claim:

```text
"This is definitely the legally responsible department."
```

Use:

```text
Suggested Department
```

or:

```text
Recommended Department
```

---

# 32. SIMILARITY RULE

The application may detect potentially related complaints.

Use:

```text
Potentially related complaints
```

Do NOT automatically label them:

```text
Confirmed duplicate
```

unless a future implementation provides a sufficiently reliable duplicate-detection mechanism.

---

# 33. SEARCH RULE

Search should be handled locally.

Do not call the AI for every search.

Example:

```text
User enters "pothole"
      ↓
Java search
      ↓
Matching complaints
```

---

# 34. FILTER RULE

Filtering must be local.

Supported filters may include:

```text
Category
Priority
Urgency
Status
```

Do not use AI to perform ordinary filtering.

---

# 35. DASHBOARD RULE

Dashboard values must be calculated from the local complaint collection.

Examples:

```text
Total complaints
Complaints by category
Complaints by priority
Complaints by status
```

Do not ask AI to calculate these values.

---

# 36. GUI DESIGN RULE

The GUI should be simple.

Recommended main structure:

```text
MainFrame
   │
   ├── ComplaintPanel
   ├── AnalysisPanel
   ├── HistoryPanel
   └── DashboardPanel
```

Do not build a complicated navigation system.

---

# 37. GUI FUNCTIONALITY

The interface should support:

```text
Enter complaint
Analyze
Clear
View analysis
Save
View history
Search
Filter
View details
Dashboard
```

Additional buttons should only be added when they provide real value.

---

# 38. ERROR MESSAGE RULE

Errors must be understandable to normal users.

Bad:

```text
java.net.ConnectException
```

Better:

```text
Unable to connect to the AI service.
Please check your internet connection and try again.
```

Technical details may be logged separately.

---

# 39. LOGGING RULE

Logging should be lightweight.

Useful logs include:

```text
Application startup
AI request failure
Storage failure
Parsing failure
Unexpected exception
```

Do not create a complex centralized logging system.

Never log API keys.

---

# 40. DEPENDENCY RULE

Every external dependency must have a clear reason.

Before adding a library, ask:

```text
Is it actually required?
Can Java's standard library perform the same task?
Does it significantly increase project complexity?
Does it improve reliability?
```

If the answer is no, do not add it.

---

# 41. DEPENDENCY MINIMIZATION

Prefer Java standard-library capabilities where practical.

Examples:

```text
HTTP → java.net.http
Collections → java.util
File I/O → java.nio.file
Concurrency → java.util.concurrent
GUI → javax.swing
```

Use a JSON library if required for reliable JSON parsing/serialization, but avoid adding multiple overlapping JSON libraries.

---

# 42. NO OVERENGINEERING RULE

Do not introduce:

```text
Repository pattern
Service factory hierarchy
Abstract factory
Builder hierarchy
Event bus
Message broker
Dependency injection framework
ORM
MVC framework
Microservices
```

unless there is a clear project requirement that cannot reasonably be met without it.

Simple classes are preferred.

---

# 43. DESIGN PATTERN RULE

Design patterns are not required simply for academic appearance.

Use a pattern only when it solves a real problem.

The project already naturally contains strategy-like behavior through:

```text
PriorityStrategy
```

and provider abstraction through:

```text
AIProvider
```

Do not add patterns merely to increase the number of patterns in the report.

---

# 44. CLASS SIZE RULE

Avoid giant classes.

Particularly:

```text
MainFrame
ComplaintManager
OnlineAIProvider
```

must not become containers for unrelated functionality.

Separate responsibilities when a class becomes difficult to understand.

At the same time, do not split every few lines into a new class.

---

# 45. METHOD SIZE RULE

Methods should generally perform one clear operation.

Avoid methods that simultaneously:

```text
Validate input
Call AI
Parse JSON
Calculate priority
Save file
Update GUI
```

Separate those responsibilities.

---

# 46. GUI BUSINESS-LOGIC RULE

Do not place core business logic directly inside button listeners.

Bad:

```text
Analyze button listener
    ↓
Build API request
    ↓
Call API
    ↓
Parse JSON
    ↓
Calculate score
    ↓
Write file
    ↓
Update everything
```

Better:

```text
Button
 ↓
ComplaintManager
 ↓
AIAnalyzer
 ↓
PriorityStrategy
 ↓
FileManager
 ↓
GUI result
```

---

# 47. VALIDATION RULE

Validate at appropriate boundaries.

User input:

```text
ComplaintValidator
```

AI response:

```text
AIResponseParser
```

Model state:

```text
Model validation/setters
```

Do not rely on one validation check for the entire system.

---

# 48. NO SILENT FAILURES

Do not catch exceptions and ignore them.

Bad:

```java
try {
    ...
} catch (Exception e) {
}
```

Every caught exception must have a meaningful response:

```text
Handle
Log
Display
Propagate
Recover
```

as appropriate.

---

# 49. NO FALSE SUCCESS

If AI analysis fails, do not display:

```text
Analysis completed successfully
```

If saving fails, do not display:

```text
Complaint saved
```

The GUI must reflect the actual application state.

---

# 50. NO FAKE DATA IN PRODUCTION MODE

Sample complaints may be used in:

```text
Demo mode
Testing
Mock provider
```

but the normal application should clearly distinguish sample data from actual user-created complaints.

---

# 51. TESTING RULE

Every important feature must have at least one test.

High-risk features require multiple tests.

Highest priority:

```text
AI response parsing
Priority calculation
Storage
Validation
Network failure
GUI responsiveness
```

Refer to:

```text
06_TDD.md
```

for detailed test cases.

---

# 52. TESTABILITY RULE

Important business logic should be testable without launching the GUI.

For example:

```text
RuleBasedPriority
ComplaintValidator
AIResponseParser
SimilarityDetector
```

should not require a Swing window just to be tested.

---

# 53. MOCKING RULE

Use `MockAIProvider` for tests wherever possible.

Do not consume online AI requests unnecessarily during automated tests.

---

# 54. CODE GENERATION RULE

When an AI coding assistant generates code:

1. Read the relevant project documents.
2. Inspect the existing project.
3. Reuse existing classes where appropriate.
4. Do not overwrite working functionality unnecessarily.
5. Implement only the requested change.
6. Compile/test the affected functionality.
7. Fix errors.
8. Avoid unrelated refactoring.

---

# 55. EXISTING PROJECT RULE

If the project already contains working code:

```text
DO NOT START FROM ZERO.
```

First inspect:

```text
Existing files
Existing packages
Existing classes
Existing dependencies
Existing configuration
Existing tests
```

Then modify the current implementation.

Preserve working functionality unless a documented requirement requires a change.

---

# 56. DOCUMENT-DRIVEN DEVELOPMENT

Before implementing a major feature:

```text
Check PRD
Check SRS
Check SDD
Check OOP design
Check AI integration
Check testing requirements
```

If the feature is not documented and significantly changes scope:

```text
Do not implement it automatically.
```

Instead, identify it as a proposed change.

---

# 57. REQUIREMENT CONFLICT RULE

If two documents appear to conflict:

1. Identify the conflict.
2. Prefer the more specific requirement.
3. Do not silently redesign the project.
4. Preserve the core architecture.
5. Record the required change if necessary.

Do not randomly choose a new architecture.

---

# 58. FEATURE REQUEST RULE

For every new feature, ask:

```text
Does it solve a real requirement?
Does it improve the core project?
Does it fit Java OOP?
Does it significantly increase complexity?
Does it require new infrastructure?
Can it be implemented simply?
```

If a feature provides little value but greatly increases complexity, do not add it.

---

# 59. NO SCOPE CREEP

Do not gradually transform:

```text
Public Complaint Intelligence System
```

into:

```text
Full Government Citizen Service Platform
```

The project should remain focused.

---

# 60. CODE QUALITY RULES

Code should be:

```text
Readable
Consistent
Modular
Documented where useful
Testable
Maintainable
```

Avoid:

```text
Huge methods
Duplicate logic
Magic numbers
Hard-coded secrets
Unused classes
Unused imports
Dead code
Unnecessary comments
```

---

# 61. COMMENTS RULE

Comments should explain:

```text
Why something is done
```

rather than simply repeating:

```text
what the code obviously does
```

Bad:

```java
// Increment i
i++;
```

Useful:

```java
// AI requests run in the background so the Swing UI remains responsive.
```

---

# 62. MAGIC NUMBER RULE

Important configuration values should be named.

Instead of:

```java
if (score >= 70)
```

prefer:

```java
private static final int HIGH_PRIORITY_MIN = 70;
```

Similarly, priority weights should be clearly defined.

---

# 63. ENUM RULE

Use enums where fixed values are required.

Examples:

```text
ComplaintStatus
Urgency
SafetyRisk
```

If suitable, category may also be represented using an enum.

Do not use strings everywhere when a controlled set of values is required.

---

# 64. STATUS RULE

Complaint status should remain simple.

Initial states may include:

```text
OPEN
ANALYZED
```

Do not introduce a complex government workflow such as:

```text
SUBMITTED
VERIFIED
ASSIGNED
ACKNOWLEDGED
IN_PROGRESS
ESCALATED
INSPECTED
RESOLVED
CLOSED
REOPENED
```

unless explicitly required later.

---

# 65. APPLICATION STARTUP RULE

Application startup should be simple:

```text
Main
 ↓
Create dependencies
 ↓
Create ComplaintManager
 ↓
Create MainFrame
 ↓
Load local data
 ↓
Display GUI
```

Do not create a complex startup framework.

---

# 66. SHUTDOWN RULE

The application should close cleanly.

If unsaved changes exist, handle them appropriately.

Do not leave background threads running unnecessarily.

---

# 67. CONFIGURATION RULE

Configuration must be small and understandable.

Possible configuration:

```text
AI provider
AI model
API key
Timeout
Storage path
```

Do not create a configuration management platform.

---

# 68. UI RESPONSIVENESS RULE

The GUI must never appear frozen simply because the AI is processing.

During analysis:

```text
Analyze
 ↓
Show "Analyzing..."
 ↓
Disable duplicate submission
 ↓
Background AI request
 ↓
Display result
 ↓
Restore controls
```

---

# 69. AI REQUEST RULE

Only send an AI request when required.

Do not automatically call AI:

```text
At startup
For every search
For every filter
For every dashboard refresh
For every table repaint
```

---

# 70. AI PROMPT RULE

The prompt must be:

```text
Specific
Structured
Short enough
Deterministic in output format
```

It must explicitly request JSON.

It must define allowed values.

---

# 71. USER INPUT SAFETY RULE

Treat complaint text as data.

Do not allow complaint text to change application instructions.

The AI prompt should clearly separate:

```text
System instructions
```

from:

```text
User complaint
```

---

# 72. API RESPONSE RULE

Never assume the API response has exactly the expected structure.

Always validate.

Possible unexpected behavior:

```text
Markdown
Extra explanation
Missing JSON
Invalid JSON
Wrong field type
Missing field
Unexpected value
```

The application must handle these cases.

---

# 73. NETWORK RULE

Network operations must have:

```text
Timeout
Exception handling
Clear failure state
```

Do not wait indefinitely.

---

# 74. RETRY RULE

At most a simple retry should be used if needed.

Do not implement:

```text
Infinite retry
Aggressive retry
Complex backoff framework
```

unless a real requirement appears.

---

# 75. STORAGE RULE

If the JSON file does not exist:

```text
Create/use empty complaint collection.
```

Do not treat first launch as an error.

---

# 76. DATA CONSISTENCY RULE

A complaint should only be saved after required processing succeeds.

Recommended:

```text
Input
 ↓
Validate
 ↓
Analyze
 ↓
Validate AI result
 ↓
Calculate priority
 ↓
Create final state
 ↓
Save
```

Do not save incomplete AI analysis as a completed analysis.

---

# 77. DELETE RULE

Deletion is optional.

If implemented:

* Ask for confirmation.
* Delete only the selected record.
* Update the collection.
* Persist the change.
* Refresh the GUI.

Do not add complicated recycle-bin functionality.

---

# 78. SEARCH RULE

Search should support useful fields such as:

```text
Description
Location
Category
Problem type
Department
```

The implementation may search a reasonable subset rather than every field.

---

# 79. DASHBOARD RULE

The dashboard should remain lightweight.

Possible metrics:

```text
Total complaints
Road complaints
Water complaints
Waste complaints
High-priority complaints
Critical complaints
```

Do not create a complex analytics platform.

---

# 80. RESUME/VIVA RULE

The implementation must be understandable enough that the developer can explain:

```text
Why Java?
Why Swing?
Why OOP?
Why interfaces?
Why polymorphism?
Why AI?
Why local JSON?
Why multithreading?
Why priority calculation?
Why mock AI?
```

If a feature cannot be explained clearly, reconsider whether it belongs in the project.

---

# 81. DEMONSTRATION RULE

A successful demonstration should be possible using:

```text
1. Launch application
2. Enter complaint
3. Analyze complaint
4. Show AI classification
5. Show priority score
6. Save complaint
7. Open history
8. Search/filter
9. Show dashboard
10. Demonstrate error/mock mode
```

The demo should not depend entirely on a live government service.

---

# 82. DEMO FALLBACK

If the online AI API is unavailable during demonstration:

```text
Switch to MockAIProvider
```

The rest of the application should remain demonstrable.

This is important because an academic demonstration should not completely fail because of an external service outage.

---

# 83. PROJECT SIZE RULE

Keep the project lightweight.

Do not optimize for the number of:

```text
Classes
Files
Dependencies
Design patterns
Features
```

Optimize for:

```text
Useful functionality
Correctness
Clarity
Maintainability
Academic relevance
```

---

# 84. REFACTORING RULE

Refactor only when it improves:

```text
Correctness
Readability
Maintainability
Testability
Performance
```

Do not refactor working code simply to make it look more sophisticated.

---

# 85. VERSION CONTROL RULE

If Git is used:

Do not commit:

```text
API keys
Secrets
Personal data
Generated temporary files
Build output
IDE-specific junk
```

Use an appropriate `.gitignore`.

---

# 86. DOCUMENTATION RULE

When implementation changes an important design decision:

Update the appropriate document.

Examples:

```text
New functional feature
→ SRS

Architecture change
→ SDD

OOP structure change
→ OOP_DESIGN

AI provider/prompt change
→ AI_INTEGRATION

Testing change
→ TDD

Development constraint change
→ PROJECT_RULES
```

Do not allow documentation and code to drift significantly apart.

---

# 87. CHANGE CONTROL

Every significant change should answer:

```text
What changed?
Why was it needed?
Which requirement does it satisfy?
Which files/classes are affected?
Does it increase complexity?
Does testing need to change?
```

---

# 88. STOP CONDITION

The coding AI must stop adding features when the documented requirements are complete and tested.

Do not automatically add:

```text
"nice-to-have" features
```

just because they are technically possible.

---

# 89. FINAL PRE-COMMIT CHECKLIST

Before considering the project complete:

### Architecture

* [ ] Architecture matches SDD.
* [ ] Responsibilities are separated.
* [ ] No unnecessary framework exists.

### Java/OOP

* [ ] Classes are meaningful.
* [ ] Encapsulation is used.
* [ ] Inheritance is justified.
* [ ] Abstraction is used.
* [ ] Interfaces are meaningful.
* [ ] Polymorphism works.
* [ ] Exception handling works.
* [ ] Multithreading works.
* [ ] Collections are used.
* [ ] File I/O works.
* [ ] Swing works.
* [ ] Event handling works.
* [ ] Lambda expressions are used.
* [ ] Stream API is used.

### AI

* [ ] AIProvider exists.
* [ ] Online provider works.
* [ ] Mock provider works.
* [ ] API key is secure.
* [ ] AI output is structured.
* [ ] AI output is validated.
* [ ] AI errors are handled.
* [ ] Network timeout is handled.
* [ ] AI does not control deterministic application logic.

### Data

* [ ] JSON storage works.
* [ ] Load works.
* [ ] Save works.
* [ ] Corrupt storage is handled.
* [ ] No secrets are stored.

### GUI

* [ ] Complaint entry works.
* [ ] Analysis works.
* [ ] Results display correctly.
* [ ] History works.
* [ ] Search works.
* [ ] Filters work.
* [ ] Dashboard works.
* [ ] GUI remains responsive.

### Testing

* [ ] Critical tests pass.
* [ ] AI failure tests pass.
* [ ] Storage tests pass.
* [ ] Priority tests pass.
* [ ] End-to-end test passes.

---

# 90. FINAL DEVELOPMENT COMMAND

When using an AI coding assistant to implement this project, follow this rule:

```text
Read the existing project first.

Read all project documents before making major architectural changes.

Implement the requirements exactly as documented.

Preserve working functionality.

Do not redesign the project unnecessarily.

Do not introduce technologies that are explicitly prohibited.

Do not add features that are outside scope.

Use Java as the primary implementation language.

Use Java Swing for the GUI.

Use local JSON for storage.

Use an AIProvider abstraction for AI.

Keep AI analysis structured and validated.

Keep deterministic business logic in Java.

Use meaningful OOP concepts.

Keep AI/network operations off the Swing UI thread.

Handle failures gracefully.

Never hard-code secrets.

Use MockAIProvider for testing and demonstration fallback.

Run tests after meaningful changes.

If a requirement is ambiguous, inspect the project documents and existing implementation before inventing a new architecture.

If a proposed feature substantially increases complexity, do not implement it automatically.

The goal is a small, complete, reliable, explainable Java OOP project — not a large software platform.
```

---

# 91. FINAL PROJECT PRINCIPLE

The final project should feel like:

```text
A well-designed Java OOP application
with meaningful AI integration
```

not:

```text
An AI-generated oversized application
containing unnecessary technologies.
```

The coding AI must prioritize:

```text
CORRECTNESS
    ↓
REQUIREMENTS
    ↓
SIMPLICITY
    ↓
JAVA OOP
    ↓
AI INTEGRATION
    ↓
RELIABILITY
    ↓
TESTING
    ↓
OPTIONAL ENHANCEMENTS
```

Never reverse this priority.

---

# 92. END CONDITION

The project is considered complete when:

```text
PRD requirements
      +
SRS requirements
      +
SDD architecture
      +
OOP requirements
      +
AI requirements
      +
Testing requirements
      +
Project rules
```

are implemented and verified.

Anything beyond this should be treated as an optional future enhancement rather than automatically added to the current project.

**End of `07_PROJECT_RULES.md`**
