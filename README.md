# Task 2: Hardware Q&A Assistant for Your Linux Laptop

A full-stack implementation of **Problem 2: A Hardware Q&A Assistant for Your Linux Laptop** built with **Spring Boot**, **Google Gemini (Function Calling)**, and **React + Bootstrap 5**.

## Key Features
- **Strictly Allow-Listed Read-Only Tool Execution:** No arbitrary shell execution (`sh -c` is never used). Only predefined read-only commands (`lscpu`, `free`, `lsblk`, `lspci`, `dmidecode`) and safe `/proc` & `/sys` reads are allowed.
- **Structured Output Parsing & Normalization:** Parses raw Linux command output into typed JSON (RAM slots, max board capacity, NVMe vs SATA, CPU topology, PCI GPUs).
- **Gemini Native Tool-Calling Loop:** Uses Gemini `functionDeclarations` + `functionResponse` so the LLM calls tools instead of guessing specs.
- **Multi-Turn Follow-Ups:** Remembers session conversation history (`"Can I add more RAM?"` → `"What speed is it?"` → `"And what about the GPU?"`).
- **Portability & Permission Handling:**
  - `AUTO` mode runs real Linux commands on Linux/WSL2 and falls back to the captured Linux laptop snapshot on Windows.
  - Includes a **Non-Root Restricted Mode** toggle to demonstrate graceful `"I don't know"` handling when `dmidecode` lacks `sudo` permissions.
- **Privacy Toggle:** Switch between **Gemini Cloud Tool-Calling** and **Local-Only Mode** (zero telemetry leaves the machine; optionally connects to local Ollama).

## Quick Start

### 1. Backend (`backend/`, Port `8086`)
```powershell
cd "backend"
# Optional: set your Gemini API key (or copy backend/src/main/resources/application-local.yml)
$env:GEMINI_API_KEY="YOUR_GEMINI_API_KEY"
mvn spring-boot:run
```

### 2. Frontend (`frontend/`, Port `5173`)
```powershell
cd "frontend"
npm install
npm run dev
```
Open `http://localhost:5173`.
