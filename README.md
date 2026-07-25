# Airport Baggage Recovery & Chain-of-Custody System

**MIT9323 Advanced Object-Oriented Programming — Integrated Project**

A production-grade, layered Java 21 system designed for Kigali International Airport (KGL) operations. The system combines a rich domain core, JDBC persistence with automatic schema bootstrapping, a virtual-thread-per-connection TCP scanner server protocol, an operational Swing desktop application ("Ramp Control"), and flexible reporting.

---

## Key Features & System Architecture

- **Domain Core**: Pure Java 21 domain model implementing domain invariants, immutability, explicit exceptions, custom policies (`SearchPriorityPolicy`, `ReleaseVerificationPolicy`, `DeliveryRoutingPolicy`), and event handling.
- **Persistence Layer**: Clean JDBC repository implementations supporting both **MySQL 8.0+** for production deployments and an **in-memory H2 database** for zero-setup offline/evaluation runs.
- **Operations Desktop (Swing GUI)**: Custom dark-themed "Ramp Control" UI using FlatLaf. Asynchronous background task execution (`BackgroundTask`) keeps the Event Dispatch Thread (EDT) non-blocking.
- **Handheld Scanner TCP Protocol**: Frame-encoded TCP protocol built using virtual threads (`Executors.newVirtualThreadPerTaskExecutor()`) to handle hundreds of concurrent scanner terminals efficiently.
- **Audit Trail & Security**: Password hashing using PBKDF2 with salt, session management, correlation ID propagation across log lines, and immutable audit logs.
- **Demo Data Seeding**: Automatic seeding of sample staff accounts, baggage cases, and custody transfers on first start.

---

## System Requirements

- **Java Development Kit (JDK)**: **Java 21 (JavaSE-21)** or higher.
- **Build Tool**: **Apache Maven 3.8+** (or Maven wrapper).
- **IDE**: **Eclipse IDE for Java Developers** (2023-09 / 2023-12 or newer recommended for Java 21 support).
- **Database**: Optional MySQL 8.0+ (if unconfigured, automatically defaults to in-memory H2).

---

## Quick Start: Running in Eclipse IDE

### Step 1: Import Project into Eclipse

1. Launch **Eclipse IDE**.
2. Go to **File → Import...**
3. Select **Maven → Existing Maven Projects** and click **Next**.
4. Click **Browse...** and select the `airport-baggage-recovery` project folder.
5. Ensure `pom.xml` is checked and click **Finish**.
6. Wait for Eclipse and Maven to build the project workspace.

### Step 2: Run the Application in Eclipse

#### Option A: Direct Java Application Launch (Recommended)
1. In the **Project Explorer**, expand `src/main/java` and navigate to package `rw.mku.baggage`.
2. Right-click [`Launcher.java`](file:///Users/havugimanabenit/Documents/MKU/CAT%20OOP%20/assignment/airport-baggage-recovery/src/main/java/rw/mku/baggage/Launcher.java).
3. Select **Run As → Java Application** (or **Debug As → Java Application**).

#### Option B: Eclipse Launch Configuration
1. Right-click the project in Project Explorer.
2. Select **Run As → Run Configurations...**
3. Under **Java Application**, select **AirportBaggageRecovery** (provided as `AirportBaggageRecovery.launch`).
4. To start with the Web Version explicitly, use **AirportBaggageRecoveryWeb** (provided as `AirportBaggageRecoveryWeb.launch`).

#### Option C: Web Dashboard Access
1. Launch the application with `web.enabled=true` (enabled by default).
2. Embedded Tomcat starts automatically on port `8080` (or configured `web.port`).
3. Open your browser and navigate to:
   - **Dashboard**: `http://localhost:8080/dashboard`
   - **API Cases Summary**: `http://localhost:8080/api/cases`
   - **Public Baggage Search**: `http://localhost:8080/`
4. Login credentials:
   - **Supervisor**: `c.uwase` / `Password123!`
   - **Agent**: `j.habimana` / `Password123!`
   - **Admin**: `administrator` / `Admin123!`
4. Click **Run**.

> **Changing Arguments in Eclipse**: To change launch modes in Eclipse, go to **Run → Run Configurations... → Arguments tab**, and enter `desktop`, `server`, `all`, or `help` under **Program arguments**.

---

## Running from Command Line (Terminal)

### 1. Compile & Build Executable JAR

```bash
# Compile and run unit tests
mvn clean test

# Package single executable shaded JAR
mvn clean package
```

### 2. Run the Application Modes

```bash
# Launch Swing Operations Desktop (Default)
java -jar target/baggage-recovery.jar desktop

# Start TCP Scanner Terminal Server
java -jar target/baggage-recovery.jar server

# Run Both TCP Server and Swing Desktop UI
java -jar target/baggage-recovery.jar all

# Display CLI Help
java -jar target/baggage-recovery.jar help
```

### 3. Alternatively Run via Maven Exec

```bash
mvn exec:java -Dexec.mainClass="rw.mku.baggage.Launcher" -Dexec.args="desktop"
```

---

## Demonstration Accounts & Credentials

The system includes pre-seeded demonstration accounts for evaluation. All accounts use the default demonstration password: `Baggage#2026`.

| Username | Full Name | Role | Access Level |
| :--- | :--- | :--- | :--- |
| `c.uwase` | Claudine Uwase | `SUPERVISOR` | Full operational control, release overrides, reporting |
| `e.nkurunziza` | Eric Nkurunziza | `PASSENGER_SERVICE_AGENT` | Case registration, search priority, passenger updates |
| `d.mukamana` | Diane Mukamana | `PASSENGER_SERVICE_AGENT` | Case registration & management |
| `j.habimana` | Jean Bosco Habimana | `BAGGAGE_HANDLER` | Custody transfers, location updates, scanner operations |
| `a.rwema` | Alphonse Rwema | `BAGGAGE_HANDLER` | Custody transfers & scanning |
| `p.nsengimana` | Patrick Nsengimana | `COURIER` | Courier deliveries & custody transfers |
| `admin` | System Administrator | `ADMINISTRATOR` | User administration & system configuration |

---

## Database Configuration

Configuration settings are loaded from `src/main/resources/application.properties` and can be overridden in `config/application.properties`.

### Default In-Memory Database (H2)
No setup required! If MySQL is not running or not configured, H2 initializes automatically in memory with full schema generation.

### MySQL Database Setup (Optional)
To use a local MySQL server:

1. Create the database:
   ```sql
   CREATE DATABASE IF NOT EXISTS baggage CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
   ```
2. Edit `config/application.properties`:
   ```properties
   db.url=jdbc:mysql://localhost:3306/baggage?useSSL=false&serverTimezone=UTC&allowPublicKeyRetrieval=true
   db.user=root
   db.password=12345
   demo.seed.enabled=true
   ```
3. Run the application; schema bootstrap and seeding will execute automatically.

---

## Repository Structure

```
airport-baggage-recovery/
├── .classpath                          # Eclipse classpath configuration
├── .project                            # Eclipse project descriptor
├── .settings/                          # Eclipse compiler & resource preferences
├── AirportBaggageRecovery.launch       # Eclipse launch shortcut
├── config/
│   └── application.properties          # Local runtime configuration
├── pom.xml                             # Maven project descriptor
├── README.md                           # Project documentation
└── src/
    └── main/
        ├── java/
        │   └── rw/mku/baggage/
        │       ├── Launcher.java       # Main CLI/GUI Launcher entry point
        │       ├── application/        # Application services & commands
        │       ├── domain/             # Entities, value objects, policies & events
        │       ├── infrastructure/     # JDBC repositories, logging & config
        │       ├── net/                # TCP scanner protocol & server
        │       └── ui/swing/           # Swing Operations Desktop GUI
        └── resources/
            ├── db/                     # SQL schema & seed scripts (MySQL & H2)
            └── application.properties  # Default application properties
```

---

## Technical Contacts & Support

- **Team Members / Authors**:
  - Havugimana Benit
  - Nshimiyimana Yves
  - Jordy Kessy
- **Course**: MIT9323 Advanced Object-Oriented Programming
- **Institution**: Mount Kigali University (MKU)
