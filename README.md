<p align="center">
  <img src="banner.svg" width="100%" alt="Twent — AI Agent for Android" />
</p>

<p align="center">
  <a href="https://github.com/Unselfisheologism/Twent/actions/workflows/build-apk.yml"><img src="https://github.com/Unselfisheologism/Twent/actions/workflows/build-apk.yml/badge.svg" alt="Build" /></a>
  <a href="https://github.com/Unselfisheologism/Twent/blob/main/LICENSE"><img src="https://img.shields.io/github/license/Unselfisheologism/Twent" alt="License" /></a>
  <a href="https://github.com/Unselfisheologism/Twent/releases"><img src="https://img.shields.io/github/v/release/Unselfisheologism/Twent" alt="Release" /></a>
  <a href="https://github.com/Unselfisheologism/Twent/stargazers"><img src="https://img.shields.io/github/stars/Unselfisheologism/Twent" alt="Stars" /></a>
</p>

<p align="center">
  <a href="https://twent.xyz">Website</a> · <a href="https://twent.xyz/#download">Download APK</a> · <a href="https://discord.gg/dUFrWm4w">Discord</a>
</p>

---

## What is Twent?

Every AI assistant on Android is a chatbot. It can write poems and answer trivia — but it cannot open Settings, tap a button, run a script, or actually do anything on your device.

Twent is a full agentic operating system for Android. It sees your screen, navigates apps, executes shell commands, connects to 1000+ external services, and runs complete Linux environments — all activated by voice or touch.

**100% free. Bring your own API keys. No accounts, no subscriptions, no vendor lock-in.**

---

## Features

### AI Chat and agents

- **Any model** — OpenAI, Anthropic Claude, Google Gemini, Groq, DeepSeek, Ollama, OpenRouter, KoboldCPP, and more via BYOK
- **Agent swarm** — Run multiple specialized agents simultaneously (Claude Code, OpenAI Codex, Hermes-Agent) each handling different domains
- **Character cards** — Customize agent personality with role cards
- **Streaming responses** — Real-time token streaming

### Overlay agent (UI automation)

The overlay agent sees your screen and acts like you:

- **Tap, swipe, scroll, type** — Control any app's UI via Android Accessibility Service
- **Extract information** — Read text from any screen, pull data from any app
- **Navigate apps** — Open apps, fill forms, submit inputs, handle dialogs
- **Shizuku integration** — Privileged API access without root
- **Screen capture** — Screenshot and analyze with vision-capable models
- **Floating overlay** — Chat ball, floating window, and fullscreen modes

### Ubuntu 24.04 terminal

Not a toy emulator — real Linux in your pocket:

- Ubuntu 24.04 LTS with full apt/dpkg
- Python 3.12, Node.js 20 LTS, Go 1.22, Rust 1.77 stable, Git 2.43
- OpenSSH, Docker CLI, tmux, vim/nano/emacs
- Agent CLIs run natively (Claude Code, Codex, Hermes-Agent)
- cron and systemd for scheduled jobs and services
- No root required

### Agentic memory and knowledge base

- **Persistent memory** — Conversation history with semantic search across all sessions
- **Obsidian-style knowledge base** — Browse and explore the AI's memory like a note vault
- **Long-context awareness** — The agent remembers across conversations

### Agent skills system

Skills are behavior bundles that give your AI instant expertise. Install a skill and the agent knows how to:

- Analyze code diffs and review PRs
- Crunch CSVs and generate reports
- Manage GitHub issues and repositories
- Interact with Notion, Slack, Gmail, and 1000+ other apps
- Write, edit, and translate content

Skills are installable, shareable, and updatable. Create your own or install from the marketplace.

### Integrations

- **MCP (Model Context Protocol)** — Connect to MCP servers for extended capabilities. Browse and install servers directly from the app.
- **1,000+ tool connectors** — Pre-authenticated connections to GitHub, Slack, Notion, Google Calendar, Jira, Linear, Airtable, and more. No OAuth setup needed.
- **Tasker plugin** — Bidirectional integration. Trigger Twent automations from Tasker, or trigger Tasker events from Twent.

### Bots and automations

Persistent, pre-configured AI agents triggered on schedules, webhooks, MCP events, or manually. Same system prompts, same tools, same LLM config as the chat agent — only the initial prompt is pre-set. The AI can also create bots for non-technical users.

### Mini apps and genUI

Create interactive HTML/CSS/JS mini-apps inside Twent:

- localStorage persistence between sessions
- Direct access to the AI model for intelligent features
- Vision-capable models for image analysis
- System notification integration
- Generative UI — let the AI build interfaces on the fly

### File generation

Generate professional files directly from chat:

- Spreadsheets (CSV/XLSX) with formatting, formulas, charts
- Presentations (PPTX) with python-pptx
- Documents (DOCX, PDF) with python-docx/reportlab
- Webpages (HTML/CSS/JS)

Files save to Downloads — accessible immediately.

### Voice control

- **Wake word** — "Hey Twent" activates hands-free
- **Push-to-talk** — Long-press to speak any command
- **Continuous listening** — Stay active for multi-step tasks
- **Siri-style ball** — Animated floating orb indicator while listening

### AI marketplace

Create and sell AI skills, mini apps, and automation templates. Set your own pricing (free or paid). Built-in analytics, ratings, and automatic updates to buyers.

---

## Privacy

| Feature | Detail |
|---|---|
| BYOK | Your API keys never leave your device |
| AES-256 encryption | All local data encrypted via Android Keystore |
| Zero telemetry | No analytics, no tracking, no phoning home |
| Local AI models | MNN-powered offline models (Phi-3.5-mini, Qwen2.5-3B, Stable Diffusion) |
| GDPR/CCPA | Article 17 right to erasure fully supported |
| No account required | No cloud dependency, no vendor lock-in |
| Minimal permissions | Only requests what is needed for functionality |

---

## Tech stack

| Layer | Technology |
|---|---|
| UI | Jetpack Compose + Material 3 |
| Architecture | MVVM + Clean Architecture |
| Async | Kotlin Coroutines + Flow |
| DI | Hilt |
| Database | ObjectBox |
| AI transport | StreamNative MQTT over Kotlin Multiplatform |
| Terminal | PRoot (Ubuntu on Android, no root) |
| GPU | OpenCL + Vulkan |
| Accessibility | Android Accessibility Service |
| Privileged access | Shizuku |
| Automation | Tasker Plugin |

---

## Supported models and providers

| Provider | Models |
|---|---|
| OpenAI | GPT-4o, GPT-4o-mini, GPT-4 Turbo, o1, o1-mini, o3-mini |
| Anthropic | Claude 3.5 Sonnet, Claude 3 Opus, Claude 3 Haiku, Claude 3.7 |
| Google | Gemini 1.5 Pro, Gemini 1.5 Flash, Gemini 2.0 Flash |
| Groq | Llama 3, Mixtral, Gemma |
| DeepSeek | DeepSeek Chat, DeepSeek Coder |
| Ollama | Any local Ollama model |
| Local (MNN) | Phi-3.5-mini, Qwen2.5-3B, Stable Diffusion |
| OpenRouter | Any OpenRouter-accessible model |
| KoboldCPP | Any KoboldCPP model |

---

## Screenshots

<p align="center">
  <img src="screenshots/Screenshot_20260421_182724_Twent.jpg" width="23%" alt="Chat interface" />
  <img src="screenshots/Screenshot_20260422_123122_Twent.jpg" width="23%" alt="Agent swarm" />
  <img src="screenshots/Screenshot_20260422_134919_Twent.jpg" width="23%" alt="Terminal" />
  <img src="screenshots/Screenshot_20260423_193640_Twent.jpg" width="23%" alt="Settings" />
</p>
<p align="center">
  <img src="screenshots/Screenshot_20260423_194608_Twent.jpg" width="23%" alt="Floating overlay" />
  <img src="screenshots/Screenshot_20260423_194632_Twent.jpg" width="23%" alt="Bots and tasks" />
  <img src="screenshots/Screenshot_20260423_212636_Twent.jpg" width="23%" alt="Toolbox" />
  <img src="screenshots/Screenshot_20260429_160053_Twent.jpg" width="23%" alt="Marketplace" />
</p>

---

## Building from source

### Prerequisites

- Android Studio Hedgehog or later
- JDK 17+
- Android SDK 35 (compileSdk)
- NDK (for native C++ components)
- CMake 3.22+

### Setup

1. Clone the repository:

   ```bash
   git clone https://github.com/Unselfisheologism/Twent.git
   cd Twent
   ```

2. Create `local.properties` with your signing and API keys:

   ```properties
   # Release signing (optional for debug builds)
   RELEASE_STORE_FILE=keystore/release.jks
   RELEASE_STORE_PASSWORD=your_password
   RELEASE_KEY_ALIAS=your_alias
   RELEASE_KEY_PASSWORD=your_key_password

   # API Keys (optional — BYOK model)
   OPENAI_API_KEY=sk-...
   ANTHROPIC_API_KEY=sk-ant-...
   COMPOSIO_API_KEY=...

   # GitHub OAuth (optional)
   GITHUB_CLIENT_ID=...
   GITHUB_CLIENT_SECRET=...
   ```

3. Open in Android Studio and sync Gradle.

4. Build:

   ```bash
   # Debug APK
   ./gradlew assembleDebug

   # Release APK (requires signing config in local.properties)
   ./gradlew assembleRelease
   ```

5. The APK is at: `app/build/outputs/apk/debug/app-debug.apk`

### Bundled Shizuku APK

To bundle the Shizuku APK for offline installation:

1. Download from https://github.com/RikkaApps/Shizuku/releases
2. Rename to `shizuku.apk`
3. Copy to `app/src/main/assets/`
4. Update `app/src/main/assets/shizuku_version.txt` to match

---

## Project structure

```
Twent/
├── app/src/main/java/com/ai/assistance/operit/
│   ├── api/
│   │   ├── chat/           # AI API providers (OpenAI, Anthropic, etc.)
│   │   └── voice/          # Voice service and wake word
│   ├── core/
│   │   ├── agent/          # Agent orchestration (v2 actions, UIAgent)
│   │   ├── chat/           # Chat message management
│   │   ├── config/         # System prompts, tool overviews
│   │   └── tools/          # Tool registration and execution
│   │       ├── defaultTool/    # Built-in tools (file, shell, web, UI)
│   │       ├── javascript/     # JS package execution
│   │       ├── mcp/            # MCP server integration
│   │       └── system/         # Accessibility and shell execution
│   ├── data/
│   │   ├── model/          # Data classes
│   │   ├── mcp/            # MCP local server
│   │   └── preferences/    # User preferences, model configs
│   ├── integrations/
│   │   ├── tasker/         # Tasker plugin integration
│   │   └── intent/         # External intent handling
│   ├── services/
│   │   ├── automation/     # Accessibility automation service
│   │   └── floating/       # Floating chat service
│   ├── ui/
│   │   ├── features/
│   │   │   ├── agents/     # Agent swarm screens
│   │   │   ├── chat/       # AI chat screen
│   │   │   ├── onboarding/ # First-run onboarding
│   │   │   ├── settings/   # Settings screens
│   │   │   ├── toolbox/    # Tool browser
│   │   │   └── packages/   # Mini-app and skill browser
│   │   ├── floating/       # Floating overlay UI
│   │   └── theme/          # Material 3 theming
│   └── voice/
│       └── v2/             # Voice agent service
├── terminal/               # Terminal module
├── tools/
│   ├── shower/             # Shower (remote agent binder)
│   ├── desktop/            # Desktop companion
│   └── mcp_bridge/         # MCP bridge CLI
├── android-skills/         # Built-in Android development skills
├── mnn/                    # Local MNN AI models
└── llama/                  # Llama.cpp integration
```

---

## Permissions

Twent requests only the permissions necessary for functionality. Camera and contacts are never requested.

| Permission | Purpose |
|---|---|
| `INTERNET` | API calls, web browsing |
| `FOREGROUND_SERVICE` | Background AI processing |
| `FOREGROUND_SERVICE_MICROPHONE` | Voice activation |
| `FOREGROUND_SERVICE_MEDIA_PROJECTION` | Screen capture for UI automation |
| `SYSTEM_ALERT_WINDOW` | Floating overlay UI |
| `ACCESSIBILITY_SERVICE` | UI automation (tap, swipe, read screen) |
| `BIND_NOTIFICATION_LISTENER_SERVICE` | Read notifications for automation |
| `RECEIVE_BOOT_COMPLETED` | Reserved for future background tasks |
| `SCHEDULE_EXACT_ALARM` | Reserved for mini-app scheduled tasks |
| `RECORD_AUDIO` | Voice commands |
| `MANAGE_EXTERNAL_STORAGE` | Full filesystem access (optional) |
| `REQUEST_INSTALL_PACKAGES` | Install bundled APKs |

---

## Comparison

| Feature | Twent | Google Gemini | ChatGPT | Claude App |
|---|---|---|---|---|
| UI automation | Yes | No | No | No |
| Full Linux terminal | Yes | No | No | No |
| Skills system | Yes | No | No | No |
| MCP integration | Yes | No | No | No |
| 1000+ tool connectors | Yes | No | No | No |
| Local AI models | Yes | No | No | No |
| Floating overlay | Yes | No | No | No |
| Bots and automations | Yes | No | No | No |
| BYOK privacy | Yes | No | No | No |
| Agent swarm | Yes | No | No | No |
| Tasker integration | Yes | No | No | No |
| Mini apps | Yes | No | No | No |
| Agentic memory | Yes | No | No | No |
| Knowledge base | Yes | No | No | No |
| Free | Yes | No | No | No |

---

## Links

- **Website**: https://twent.xyz
- **Download**: https://twent.xyz/#download
- **Discord**: https://discord.gg/dUFrWm4w
- **GitHub**: https://github.com/Unselfisheologism/Twent
- **Contact**: jeffrinjames@twent.xyz
- **X (Twitter)**: https://x.com/Jeff9James
