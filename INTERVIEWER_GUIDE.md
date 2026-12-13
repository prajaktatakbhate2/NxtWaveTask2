# Interviewer Guide — Running & Testing LinuxSpec AI (Task 2)

This guide covers starting **Problem 2: A Hardware Q&A Assistant for Your Linux Laptop** and verifying its **tool-calling design, allow-listed safety controls, parsing, permissions, accuracy, portability, and privacy**.

---

## 1. Prerequisites

- **Java 17+** & **Maven 3.8+** (or **Spring Tool Suite (STS)**)
- **Node.js 18+** & **npm**
- *(Optional)* A **Gemini API Key** (`https://aistudio.google.com/apikey`).
  - With a key: uses **Gemini native function-calling** (`functionDeclarations` / `functionResponse` with `gemini-3.5-flash-lite`).
  - Without a key (or in **Local-Only Privacy Mode**): runs a strictly grounded local planner/formatter (or optional local Ollama) with zero telemetry leaving the machine.

---

## 2. Where to Insert the Gemini API Key (Optional)

- **Option A — `application-local.yml` (Recommended):** Create `backend/src/main/resources/application-local.yml` (gitignored, auto-imported by `application.yml`):
  ```yaml
  gemini:
    api-key: "YOUR_GEMINI_API_KEY"
  ```
- **Option B — STS Run Configurations:** Right-click `HardwareQaApplication.java` → **Run As** → **Run Configurations...** → **Environment** tab → add `GEMINI_API_KEY`.
- **Option C — PowerShell CLI:** `$env:GEMINI_API_KEY="YOUR_GEMINI_API_KEY"` before `mvn spring-boot:run`.

---

## 3. Start the Application

### Part A — Spring Boot Backend (Port `8086`)

- **Option 1 (STS):** **File** → **Import...** → **Maven** → **Existing Maven Projects** → select `task 2/backend` → right-click `HardwareQaApplication.java` → **Run As** → **Spring Boot App**.
- **Option 2 (Terminal):**
  ```powershell
  cd "backend"
  mvn spring-boot:run
  ```
  Verify `Tomcat started on port 8086 (http)` in the console.

### Part B — React + Bootstrap Frontend (Port `5173`)
```powershell
cd "frontend"
npm install
npm run dev
```
Open **`http://localhost:5173`**.

---

## 4. Guided Test Scenarios

### Test 1: RAM Upgrade Calculation (PDF Example)
1. Click **"Can I add more RAM, and how much?"**.
2. **Expected:**
   - Calls `inspect_memory` (`free -b`) and `inspect_memory_slots` (`dmidecode -t memory`).
   - Replies accurately: *"16 GB in 1 of 2 slots. The board supports up to 64 GB, so you can add a stick of up to 32 GB."*
   - Right panel (**Tool-Calling & Parser Inspector**) shows the exact read-only commands, normalized JSON (`usedSlots: 1`, `totalSlots: 2`, `recommendedMaxSingleStickGb: 32.0`), and raw output.

### Test 2: Storage NVMe Check & Multi-Turn Follow-Ups
1. Click **"Is my SSD NVMe?"** → calls `inspect_storage` (`lsblk -J ...`), confirms `nvme0n1` (`Samsung SSD 980 PRO 1TB`, `nvme`).
2. Immediately ask the follow-up: **"and what about the GPU?"** → calls `inspect_pci_gpu` (`lspci -nn`), reports Intel Iris Xe Graphics & NVIDIA GeForce RTX 3050 Mobile.

### Test 3: Permissions & Accuracy ("I Don't Know" Without Hallucinating)
1. Change **Execution Mode** (left panel) to **`Non-Root Linux (dmidecode Permission Denied)`**.
2. Ask **"Can I add more RAM, and how much?"**.
3. **Expected:** `inspect_memory_slots` returns `PERMISSION_DENIED`. The assistant shares the confirmed `16.0 GB` total from `free`, explicitly says **it doesn't know** the slot count or max board capacity because `dmidecode` requires root (`sudo`), and never invents numbers.

### Test 4: Allow-List Safety Verification
1. Click **Test Safety Block (`rm -rf /`)** in the left panel.
2. **Expected:** Backend returns **`403 Forbidden: Blocked non-allow-listed tool request: rm -rf /`**. No arbitrary shell execution (`sh -c`) exists anywhere in the codebase.

### Test 5: Privacy Mode (`Local-Only`)
1. Switch **Privacy Mode** to **`Local-Only (Zero data leaves machine)`**.
2. Ask **"How much RAM do I have?"** → answers accurately using local tool execution and local parsing without making any external API call.

### Test 6: Automated Unit Tests
```powershell
cd "backend"
mvn test
```
Verifies allow-list rejection (`rm -rf /`, `bash -c ...`), `dmidecode`/`lsblk` parsers, and non-root `"I don't know"` accuracy.
