# Airport Baggage Recovery & Chain-of-Custody System
## Technical Architecture & Design Document

**Course**: MIT9323 Advanced Object-Oriented Programming  
**Institution**: Mount Kigali University (MKU)  
**Team Members**:
- **Havugimana Benit**
- **Nshimiyimana Yves**
- **Jordy Kessy**

---

## 1. Executive Summary & System Capabilities

The **Airport Baggage Recovery and Chain-of-Custody System** is an enterprise-grade Java 21 software solution designed to reconcile mishandled baggage, enforce an immutable chain of custody, and ensure high concurrency performance across desktop terminals, handheld TCP scanners, and a web-based supervisor dashboard.

### Key Invariants & Features
1. **BagTag Standard**: Enforces 10-digit IATA baggage tag format (`0731402118`) with numerical validation.
2. **Single Current Custodian Rule**: Every bag in custody has at most ONE designated staff member responsible for it. Handover operations are atomic database transactions.
3. **Interchangeable Release Verification Policies**: Strategy pattern supporting standard desk release (matching claim check + identity) and exceptional supervisor override release.
4. **Framed TCP Scanner Protocol**: Binary 4-byte big-endian length-prefixed framing over raw TCP sockets with UTF-8 JSON payload encoding.
5. **Embedded Jakarta Servlet Dashboard**: Embedded Apache Tomcat 10 server exposing real-time KPI metrics, case searching, timeline inspection, and CSV exports.

---

## 2. System Architecture & Component Model

The system follows a clean multi-tier architecture separating domain rules, application services, infrastructure persistence, TCP messaging, and presentation layers.

```mermaid
graph TD
    subgraph Presentation Layer
        SwingApp["Desktop Swing Operations App"]
        WebDash["Embedded Tomcat Web Dashboard"]
        ScannerApp["Handheld Terminal Scanner App"]
    end

    subgraph Application Service Layer
        AppCtx["Application Context"]
        CaseSvc["Case Service"]
        CustodySvc["Custody & Scan Service"]
        AuthSvc["Authentication Service"]
        ReportSvc["Stream Reporting Service"]
    end

    subgraph Domain Layer
        BaggageCase["BaggageCase (Entity)"]
        ReleasePolicy["ReleaseVerificationPolicy (Strategy)"]
        DomainEvents["Domain Events (Sealed)"]
    end

    subgraph Infrastructure & Persistence Layer
        DB["MySQL / H2 Database (HikariCP)"]
        TCPServer["Framed TCP Protocol Server"]
        Security["PBKDF2 Password Hasher"]
    end

    SwingApp --> AppCtx
    WebDash --> AppCtx
    ScannerApp --> TCPServer
    TCPServer --> AppCtx

    AppCtx --> CaseSvc
    AppCtx --> CustodySvc
    AppCtx --> AuthSvc
    AppCtx --> ReportSvc

    CaseSvc --> BaggageCase
    CustodySvc --> ReleasePolicy
    AuthSvc --> Security
    CaseSvc --> DB
    CustodySvc --> DB
```

---

## 3. Case Lifecycle & State Machine

Every baggage case transitions through a strictly governed state machine. Direct illegal transitions (e.g. `REPORTED` -> `RELEASED`) throw `IllegalCaseTransitionException`.

```mermaid
stateDiagram-v2
    [*] --> REPORTED : Passenger Registers Case
    REPORTED --> SEARCHING : Tracing Initiated
    SEARCHING --> LOCATED : Tag Matched via Scan
    LOCATED --> IN_CUSTODY : Staff Accepts Custody
    IN_CUSTODY --> READY_FOR_RELEASE : Verification Passed
    READY_FOR_RELEASE --> RELEASED : Handed to Passenger
    RELEASED --> CLOSED : Case Formally Closed
    CLOSED --> [*]

    IN_CUSTODY --> IN_CUSTODY : Custodian Handover
    READY_FOR_RELEASE --> IN_CUSTODY : Verification Failed
    REPORTED --> CLOSED : Unrecoverable Write-off
```

---

## 4. Single-Custodian Concurrency Control

To prevent simultaneous release or double handover of the same bag across concurrent scanner clients, the system combines **Atomic Compare-And-Set**, **Database Row Locking (`SELECT ... FOR UPDATE`)**, and **Java Concurrency Barriers (`CyclicBarrier`)**.

```mermaid
sequenceDiagram
    autonumber
    actor HandlerA as Baggage Handler A
    actor HandlerB as Baggage Handler B
    participant DB as MySQL Database
    participant CustodySvc as Custody Service

    HandlerA->>CustodySvc: transferCustody(Case-1, To: HandlerA, ExpectedFrom: Null)
    HandlerB->>CustodySvc: transferCustody(Case-1, To: HandlerB, ExpectedFrom: Null)

    Note over CustodySvc,DB: Exclusive Row Lock acquired by HandlerA first
    CustodySvc->>DB: SELECT * FROM baggage_case WHERE ref = 'KGL-2026-000001' FOR UPDATE
    DB-->>CustodySvc: Case row (Custodian: Null, Version: 1)

    CustodySvc->>DB: UPDATE baggage_case SET custodian_id = 100, version = 2 WHERE version = 1
    DB-->>CustodySvc: 1 row updated (SUCCESS)

    Note over CustodySvc,DB: HandlerB transaction proceeds after row lock release
    CustodySvc->>DB: SELECT * FROM baggage_case WHERE ref = 'KGL-2026-000001' FOR UPDATE
    DB-->>CustodySvc: Case row (Custodian: 100, Version: 2)

    CustodySvc-->>HandlerB: Throws CustodyConflictException ("Bag is already held by Handler A")
```

---

## 5. Test Suite & Verification Results

All 6 core unit and integration test suites compile cleanly and pass 100%:

| Test Suite | Class Name | Scope & Verification | Status |
| :--- | :--- | :--- | :--- |
| **Domain Model** | `BaggageCaseDomainTest` | 10-digit BagTag validation, Passenger invariants, state transitions | **PASSED** |
| **Release Policies** | `ReleasePolicyTest` | Standard 2-of-3 desk policy vs Exceptional Supervisor Approval | **PASSED** |
| **Concurrency Barrier** | `CustodyConcurrencyBarrierTest` | Barrier test verifying atomic single-custodian rule under multithreaded contention | **PASSED** |
| **TCP Framing Codec** | `ProtocolFrameCodecTest` | Framing header length, UTF-8 parsing, non-positive lengths, frame size limits | **PASSED** |
| **Security & RBAC** | `SecurityAndRoleAuthTest` | PBKDF2 salt generation, password matching, role permission enforcement | **PASSED** |
| **Stream Reporting** | `StreamReportingTest` | Java 21 Collectors, ageing window grouping, CSV export generation | **PASSED** |

---

## 6. Project Authors & Team Credits

- **Havugimanabenit**
- **Nshimiyimana Yves**
- **Jordy Kessy**

*Mount Kigali University (MKU) — Department of Information Technology*
