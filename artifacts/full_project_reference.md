# FamilyChore: Full Project Reference & Master Plan
**Version: 1.1**

This document serves as the comprehensive "Source of Truth" for the **FamilyChore** project, consolidating vision, requirements, technical architecture, and the phased implementation roadmap.

---

## 1. Project Vision
FamilyChore is a high-engagement, gamified Kotlin Multiplatform (KMP) application designed to manage family chores locally and securely.
- **Privacy First**: No third-party cloud sync or analytics. Data stays on the home network.
- **Gamified Economy**: Points-based reward system with parental oversight.
- **Offline-First**: Mobile clients work without active internet, syncing with the local Ktor server when available.

---

## 2. Technical Stack
- **Languages**: Kotlin (100%).
- **UI**: Compose Multiplatform (Android, iOS, JVM).
- **Architecture**: MVI (State, Action, Event) with a strict Root/Screen composable split.
- **Dependency Injection**: Koin.
- **Database**: Room KMP (Single Source of Truth).
- **Networking**: Ktor (Client & Server) + WebSockets for real-time alerts.
- **Build System**: Gradle with custom Convention Plugins in `:build-logic`.
- **Testing**: JUnit5, AssertK, Turbine, Ktor MockEngine.

---

## 3. Core Architectural Principles
1. **Multi-Tenancy**: Every database entity and API request is scoped via `familyId`.
2. **Role-Based UX**: The app binary is unified, but UI branches into `Parent` or `Child` dashboards upon authentication.
3. **SSOT**: Room is the single source of truth; networking only updates the database.
4. **Local Network Discovery**: Automated scanning (mDNS) or QR-based IP exchange for server pairing.
5. **Mandatory PIN Protection**: Security gating where every app session start requires user selection and PIN verification, even if an auth token exists.

---

## 4. Architecture Diagrams

### A. Phased Onboarding (QR Handshake)
```mermaid
sequenceDiagram
    participant P as Parent Device
    participant S as Ktor Server
    participant C as Child Device

    P->>S: Generate Pairing Token
    S-->>P: Token + Server IP + FamilyID + UserID
    P->>P: Display QR Code (Full Credentials)
    C->>P: Scan QR Code
    C->>C: Save Credentials to Storage
    C->>S: Immediate Authentication
    S-->>C: Pairing Success -> Navigate to Dashboard
```

### B. App Startup & Session Flow
```mermaid
flowchart TD
    Start((App Start))
    Init{Routing Check}
    Dashboard[Dashboard]
    UserSelection[Profile Selection]
    Discovery[Server Discovery]
    Welcome[Welcome]
    CreateFamily[Setup Family]
    QrScanner[QR Scanner]
    PinSetup[PIN Setup]
    PinEntry[PIN Entry]
    LogoutCheck{Server Online?}

    Start --> Init
    Init -->|Token Exists| UserSelection
    Init -->|No Token, Server Online| Welcome
    Init -->|No Server / Offline| Discovery
    
    Discovery --> Welcome 
    Welcome -->|Setup Family| CreateFamily
    Welcome -->|Join Family| QrScanner
    Welcome -->|Existing Family| UserSelection
    
    QrScanner -->|Scan Full Creds| Dashboard
    CreateFamily -->|Success| PinSetup
    UserSelection -->|Select Profile| PinEntry
    
    PinSetup --> Dashboard
    PinEntry --> Dashboard
    
    Dashboard -->|Logout Action| LogoutCheck
    LogoutCheck -->|Yes| UserSelection
    LogoutCheck -->|No| Discovery
```

### C. Chore Verification Flow
```mermaid
sequenceDiagram
    participant C as Child Device
    participant S as Ktor Server
    participant P as Parent Device

    C->>C: Take Live Photo
    C->>S: Submit Chore (Photo + Metadata)
    S->>P: WebSocket Alert (New Verification)
    P->>S: Approve/Reject
    S->>C: Points Awarded / Try Again
```

---

## 5. Detailed Implementation Roadmap

### Phase 1-5: Foundation (COMPLETED)
- Build logic, `Result` wrappers, `SafeCall`, `UiText`, and Room/Ktor factory setup.

### Phase 6: Onboarding & Secure Pairing (COMPLETED)
- **Server Discovery**: Automated search (mDNS/LAN) and IP caching for seamless server connection.
- **QR Handshake**: Camera scanning for device linking.
- **Family Creation**: Parent-driven family initialization and auto-pairing.
- **Profile Selection & PIN**: Setup & Verify modes with 4-digit security.

### Phase 6.5: Smart Startup & Connectivity (COMPLETED)
- **Health-Aware Startup**: Perform fast health check on cached server URL before navigating.
- **Real-time Connectivity**: Global `isServerReachable` monitor for unified state tracking.
- **Graceful Fallback**: Re-entry to Server Discovery if the cached server is offline.

### Phase 6.7: PIN Protection & QR Optimization (COMPLETED)
- **PIN Gating**: Security enhancement where even with a valid session token, the app routes through `UserSelection` and `PinEntry` on startup.
- **Enriched QR Onboarding**: QR codes now carry full credentials (`serverIp`, `familyId`, `userId`, `token`), enabling instant onboarding directly to the `Dashboard`.
- **Session Management**: Added `clearAuth()` to allow clearing session data (logout) while preserving server/family configuration for quick profile switching.

### Phase 6.8: Server-Side Persistence (COMPLETED)
- **SQLite Database**: Migrated server from volatile in-memory storage to a persistent SQLite file using **Exposed** ORM.
- **Auto-Schema**: Automatic table creation for Families, Users, and PINs.

### Phase 7: The Points Economy (ACTIVE)
- **Goal**: Implement the core token economy.
- **Scope**: `Transaction` models, `TransactionRepository`, and Parent/Child Dashboards showing point balances and history.

### Phase 8: Task Management
- **Goal**: Core chore functionality.
- **Scope**: Chore assignment (Parent), task list viewing (Child), and live-photo-only verification submission.

Phases 9 to 12 are listed in `implementation_plan.md`.

### Phase 13: Server Management Website & Logs (PLANNED, #116)
- **Goal**: See the server's logs and state in a browser.
- **Scope**: HTTPS-only website inside `:server` on port 8081 with its own operator key, reachable in the home network by default; server key and self-signed certificate; file logs; log, activity and status pages.

### Phase 14: HTTPS for All Apps (PLANNED, #115)
- **Goal**: Nobody on the home network can read or fake the traffic between the apps and the server.
- **Scope**: HTTPS and `wss://` on Android, iOS and desktop with the same server key, pinned by its fingerprint from the pairing QR or a typed code. No cleartext, debug included. Every device pairs once more.

### Phase 15: Server Backups (PLANNED, #119 part A)
- **Goal**: No family data is lost with the server's disk.
- **Scope**: Encrypted backups of database, photos and server key; manual and daily, 7 daily and 4 weekly, with a second place.

### Phase 16: Entries Newer than a Backup (PLANNED, #117)
- **Goal**: After a restore, a parent decides what happens to newer entries on the devices.
- **Scope**: Data id that changes with every restore; the parent adds the newer entries to the backup or continues with the backup only, one choice per family.

### Phase 17: Restore & Debug (PLANNED, #119 part B)
- **Goal**: Bring a server back safely and look into a running one.
- **Scope**: Checked restore at restart with a safety backup, server key rules, pairing QR for a family, debug page.

---

## 6. Domain Rules
- **Live Photo Only**: Chore verification MUST use a live camera photo (no gallery uploads).
- **Parental Override**: Parents can reset any child's PIN and override chore states.
- **Session Security**: Active tokens do not bypass PIN entry on app launch; they only bypass the full server pairing flow.
