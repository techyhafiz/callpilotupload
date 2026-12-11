# CallPilot Flagship UX & App Flow Architecture

## Problem Statement
**How might we** organize CallPilot into a calm, light-theme consumer-flagship AI phone — with once-only full-screen onboarding, a 3-tab + floating Keypad layout (`Home`, `Contacts`, `Jarvis`), unmistakable 3-state in-call button hierarchy, a unified Compose Settings hub, and 2 real Android home-screen widgets?

---

## Recommended Direction
Make **everyday calling effortless** and **Jarvis conversational**, while moving every engineering/setup control out of the daily path into a unified Compose Settings hub. Every surface gets **one job and zero duplication**:

1. **Startup & Full-Screen Onboarding (First Launch Only)**:
   - **Step 1 — Permissions & Roles**: Phone, Contacts, Call Log, Microphone, Notifications + Default Phone App (`ROLE_DIALER`) + Caller ID & Spam Shield (`ROLE_CALL_SCREENING` — powers zero-ring `140` telemarketer blocking).
   - **Step 2 — AI Keys & Call Bridge *(Skippable)***: Gemini/Groq API keys + built-in Wireless Call Bridge activation.
   - **Step 3 — Jarvis & Personas *(Skippable)***: Default Jarvis persona (+ import common templates & custom persona).
   - **Step 4 — Caller Groups & Contacts *(Skippable)***: Common Caller Groups (`Family`, `College`, `Faculties`, `Friends`, etc.) + quick contact assignment.
   - **Every subsequent launch**: Opens straight to **Home** (or opens the **Keypad sheet** automatically if *"Open dialpad at launch"* is enabled in Settings). Re-runnable anytime via **Settings → AI Engines & Bridge → Setup Wizard**.

2. **Main Navigation: 3 Tabs + Floating Keypad FAB**:
   - **Bottom Bar**: `Home` · `Contacts` · `Jarvis` (strict light theme, crisp pill active indicator + clear labels).
   - **Floating Keypad FAB**: Appears on `Home` and `Contacts` (hidden on `Jarvis` so it never overlaps the chat composer). Tapping opens the fast slide-up **T9 Smart Keypad sheet**.

3. **Canonical Screen-by-Screen Layout**:
   - **Tab 1 — `Home`**: Search bar + Settings gear; optional ongoing call / missing role banners; toggleable **Favorites** strip and canonical **Action Inbox** (stacked dismissible capsules for Scheduled AI Calls, Callback Requests, & Urgent Caller Notes — single home, not duplicated on `Jarvis`); `All` · `AI handled` · `Missed` · `Outgoing` · `Incoming` filter chips; Call History + 1-line AI summaries with `View call` transcripts.
   - **Tab 2 — `Contacts`**: Search bar + `+ Add Contact` + Settings gear; Favorites strip; horizontal **Caller Group Filter Chips** (`All`, `Family`, `College`, `Faculties`, `Friends`, etc.) with inline **Group AI Policy Card** + 1-tap `Edit Rule`; A–Z Contact List with subtle group pills and 1-tap Call.
   - **Tab 3 — `Jarvis` (3-Zone Chat-First Canvas)**: Active Persona pill + live Bridge health badge + Settings gear; toggleable **Compact Mode Bar** (`Busy`, `Driving`, `Sleeping`, `Exam`, `Lecture`, `Off`); single horizontal **Quick Pills Strip** (`Self Call (AI)`, `Ask AI to call`, `Personas`, `Groups`, `Memory`, `Schedules` opening dedicated sheets); and Hero **Jarvis Chatbox** with full-screen expand & voice read-back.

4. **Strict 3-State In-Call Hierarchy**:
   - **Incoming Call**: `Answer` (green), `Decline` (red), `Screen with AI / Accept for AI` (prominent pill) + auto-answer countdown pill (`Cancel`).
   - **AI-Active Call**: Streaming transcript center-stage, primary `Take Over Call`, private `Whisper` bar, `End Call`, and collapsible `Engines` chip (`Groq` / `Indic-HI`).
   - **Human-Active Call**: Clean dialer grid (`Mute`, `Keypad`, `Speaker`, `Record`, `Live Captions`, `Hand to Jarvis`) + primary `End Call`.

5. **Unified Compose Settings Hub (4 Categories)**:
   - **Calling & Dialer** (Default Dialer, Open Dialpad at Launch, Incoming/Vibrate/Audio/Proximity toggles, Call Recording, Speed Dial, Google Sync & VCF/JSON Import/Export)
   - **Spam & Blocking** (**Block all 140 telemarketers** default OFF zero-ring, Block Unknown, Block Hidden, Manage Blocked Numbers)
   - **Jarvis & Personas** (Active Persona & Voice, AI Dictionary, In-App Card Pinning toggles, Home-Screen Widget Pinning)
   - **AI Engines & Bridge (Advanced)** (Gemini/Groq API Keys, Built-in Wireless Call Bridge status/activation, Groq Rescue, IndicConformer-HI, Mic/WAV Test Bench, Re-run Setup Wizard)

6. **2 Real Android Home-Screen Widgets (1:1 Synced with App State)**:
   - **CallPilot Jarvis Control Widget** (`4×1` / `4×2`): Mode indicator + 1-tap `Busy / Drive / Exam / Sleep / Off` toggles + `Ask Jarvis` & `Self Call` quick launch.
   - **CallPilot Action Inbox Widget** (`4×2`): Upcoming Scheduled AI Calls + Callback Requests / Urgent Notes with direct launch into CallPilot.

---

## Key Assumptions to Validate
- [ ] **Role Adoption in Onboarding**: Users grant both `ROLE_DIALER` and `ROLE_CALL_SCREENING` during Step 1 so zero-ring `140` telemarketer blocking works immediately.
- [ ] **Floating Keypad Ergonomics**: Slide-up T9 Keypad FAB on `Home` and `Contacts` feels instantaneous (with *"Open dialpad at launch"* optional fallback).
- [ ] **Widget Broadcast Latency**: Widget mode toggles update `Config` + `AiCallSessionManager` + launcher RemoteViews immediately even when CallPilot is backgrounded.

---

## Not Doing (and Why)
- **Not rewriting deep legacy utilities (VCF import/export, Call History JSON backup, Speed Dial, Call Recording settings) in Compose** — launching proven sub-activities from the Compose Settings Hub avoids regressions.
- **Not shipping 3+ separate launcher widgets** — 2 focused, resizable widgets cover Mode switching, Quick Talk/Ask, and Action Inbox cleanly.
- **Not adding dark theme** — CallPilot enforces Strict Light Theme Only.
- **Not duplicating Schedules/Notes across Home and Jarvis** — Home displays the live Action Inbox; Jarvis shows them on demand via Quick Pills or conversation.
