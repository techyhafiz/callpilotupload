# CallPilot Conversational Engine, Per-Contact Personas & Persona Studio

## Problem Statement
*How might we make CallPilot converse like a genuinely natural, socially-aware human representative — adapting effortlessly across your Mom, professors, friends, and unknown callers via a clean `Contact → Group (incl. Unknown) → Global` persona hierarchy — while letting users craft or share custom personas in seconds?*

---

## Recommended Direction

### 1. "Just Talk, Man" Anti-Robotic Call Engine
- **Zero Turn-1 Interrogation**: Rewrite caller etiquette (`AiSettingsStore` + `AiVaultStore`) so Jarvis **never** opens calls by demanding *"kya kaam hai?"*, *"what is the reason?"*, or *"please leave a message"*. It greets naturally for the relationship, converses naturally for a few turns, and only asks gently if something is still unclear — quietly saving structured notes in the background.
- **Adaptive Relationship Intro (`Adaptive / Upfront AI / Subtle`)**:
  - *Friends / College*: Casual AI intro (*"Hey [FirstName], Jarvis bol raha hoon — [Owner] abhi busy hai..."*).
  - *Family / Relatives*: Warm, respectful intro with Indian honorifics (`Aap / Ji`).
  - *Faculties / Work*: Polite, formal assistant intro (`Sir / Ma'am`).
  - *Unknown*: Neutral gatekeeper (*"Hello, main Jarvis bol raha hoon, [Owner] ka assistant — kaun bol rahe hain?"*), protects location/schedule, guides deliveries with zero OTPs/PINs.
- **Dynamic Owner Name**: Remove hardcoded `"Hafiz"` from default persona & group templates so CallPilot dynamically substitutes the configured owner name everywhere.
- **Smart Turn-Taking Split**:
  - *Incoming calls*: Greet right away (~0.5s after connect) so callers never hear awkward dead air.
  - *Outbound AI calls* (*"Ask AI to call"* / Scheduled calls): Wait for the recipient's *"Hello?"* first (with a **~2.2s silence fallback**) before delivering the crisp 1–2 sentence opening.
- **Auto-Mirror Language & Indian Honorifics**: Start in the resolved group/persona language, then mirror English / Hindi / Hinglish seamlessly (`Aap / Ji / Sir / Ma'am` vs. `Tum / Yaar / Bhai`).
- **Spam Auto-Cutoff (`end_call`)**: Expose `end_call` to Gemini Live so pushy spam/sales calls get a firm 1-line polite close and disconnect automatically once final audio finishes.
- **Zero-Config Social Register Auto-Detection**: When a contact has no explicit Contact or Group override, inspect saved name cues (`Mom / Maa / Ammi`, `Papa / Dad`, `Prof. / Dr. / Sir / Ma'am`, `Uncle / Aunty`) so Jarvis never slips into casual slang with elders or faculty.
- **Strictly-Isolated Relationship Continuity**: Inject the last 1–2 call summaries *only* for verified saved contacts (zero cross-caller leakage) so Jarvis remembers prior context on repeat calls.
- **Mid-Call Emergency Pivot + Live Steer Chips**: Any witty/casual persona instantly drops humor on genuine emergencies and triggers `handoff_to_user`; the live call dock exposes 1-tap steer whisper chips (`More formal`, `Switch to Hindi`, `Switch to English`, `Wrap up now`).

### 2. 3-Tier Persona Hierarchy (`Per-Contact → Group (incl. Unknown) → Global`)
- **Built-In Editable `Unknown` Group**: First-class Caller Group alongside `Family`, `College`, `Faculties`, `Friends`, `Relatives`, `Work` (appearing in `Contacts` and `Jarvis → Groups`), defaulting to neutral gatekeeper + spam cutoff.
- **Full Per-Group & Per-Contact Customization Knobs**:
  - Assigned Persona override (`Use Active Persona` / `Inherit` or any custom persona)
  - Tone & Formality chips (`Warm`, `Witty`, `Formal`, `Casual`, `Desi`, `Respectful`, `Crisp`)
  - Reply Length (`Ultra-brief`, `Balanced`, `Conversational`)
  - AI Disclosure style (`Adaptive`, `Upfront AI`, `Subtle Assistant`)
  - Custom Greeting line, Catchphrases, and `"Never say / Always avoid"` rules
  - Sanitized JSON Import / Export for sharing or backing up group profiles
- **Per-Contact Assignment (2 Surfaces)**:
  - **Contact Details Card**: Single crisp `"AI Persona & Rules"` row displaying the resolved source (e.g., `"Inherited: College • Jarvis"` or `"Custom: Executive"`) that opens a light-theme sheet to pick a persona or customize per-contact rules.
  - **Jarvis Chat**: Conversational control (*"Use Executive for Prof. Sharma"*, *"Talk more formally to Rahul next time"*, *"Reset Mom's persona"*).

### 3. Hybrid Custom Persona Studio (Light Theme)
- **1-Line AI Magic Generator**: Type what you want (*"Funny Mumbai buddy who calls me Bhai and talks respectfully to elders"*) → auto-fills all persona fields (with deterministic offline fallback).
- **Full Visual Editor**:
  - Name, *"Call me"* (`Sir / Boss / Bhai / Name`), Gemini Voice picker (`Charon`, `Aoede`, `Kore`, `Puck`, `Fenrir`) with **1-tap Spoken Greeting Preview** + **"Try Live (Self Call)"**
  - Tone & Formality chips, Reply Length, AI Disclosure style, Custom Greeting, Catchphrases, and `"Never say / Always avoid"` rules
  - Optional toggle: *"Customize how they talk to callers separately"* (simple unified setup when off)
  - **Sanitized JSON Import / Export**: Automatically strips owner name, private memories, and phone numbers before sharing.

---

## Key Assumptions to Validate
- [ ] **"Just talk" naturally without rambling**: Real calls feel conversational without Turn-1 voicemail prompts while staying 1–2 sentences per turn (`Ultra-brief / Balanced / Conversational`).
- [ ] **Outbound wait-for-"Hello?" timing**: ~2.2s silence fallback handles quiet pickups smoothly without talking over recipients who say *"Hello?"*.
- [ ] **Zero-config cues vs. overrides**: Heuristic name cues (`Mom`, `Prof.`, `Dr.`, etc.) avoid awkward formality mistakes while cleanly yielding whenever a Contact or Group override exists.

---

## MVP Scope
- **In**: Anti-robotic etiquette + smart outbound wait-for-"Hello?" + dynamic owner name + auto-mirror honorifics + spam `end_call` + zero-config register cues + contact-isolated continuity + mid-call emergency pivot & live steer chips + built-in `Unknown` group + `Per-Contact → Group → Global` resolution + Contact Card row/sheet + Jarvis chat commands + Hybrid Persona Studio (Magic AI generator + Voice Greeting Preview + `Try Live` + sanitized JSON export/import).
- **Out (for now)**: Post-call feedback popups/chips, caller-roleplay sandbox, voice cloning, and per-Mode × per-Group matrix.

---

## Not Doing (and Why)
- **No post-call rating/feedback chips on Call History** — keeps call history clean; tuning happens naturally in Jarvis Chat (*"Talk more formally to X next time"*).
- **No separate "Test as Caller" roleplay mode** — Voice Greeting Preview + 1-tap `Try Live (Self Call)` keeps testing simple.
- **No voice cloning / custom voice recordings** — Gemini live voices + Custom Greeting + Catchphrases cover custom voice personality cleanly without cloning latency or privacy issues.
- **No per-Mode × per-Group persona matrix** — `Contact → Group (incl. Unknown) → Global` gives complete control without configuration sprawl.
