# Modbus Poll for Android

A Modbus **RTU master** for Android 9+ (API 28) that talks to RS-485 devices through a **USB-OTG cable and a USB→RS485 adapter**.
It works like *Modbus Poll* on Windows (periodic read, write, hex traffic log) and adds a **Lua scripting engine** for automation.

The **Help** tab inside the app contains the Lua syntax guide, the complete function reference and runnable examples (with *Copy* and *Insert into script* buttons).

---

## 1. Contents
1. [Install / build](#2-install--build)
2. [Hardware](#3-hardware)
3. [Connect tab](#4-connect-tab)
4. [Poll tab](#5-poll-tab)
5. [Traffic tab](#6-traffic-tab)
6. [Workspace save / load](#7-workspace-save--load)
7. [Lua scripting](#8-lua-scripting)
   - [Quick start](#81-quick-start) · [Addressing](#82-addressing) · [Data types & byte order (floats!)](#83-data-types--byte-order) · [Error handling](#84-error-handling-success--timeout--exception) · [Function reference](#85-function-reference) · [Recipes](#86-recipes) · [Formatting, bit fields & lookups](#87-formatting-bit-fields--text-lookups)
8. [Supported function codes](#9-supported-function-codes)
9. [Troubleshooting](#10-troubleshooting)

---

## 2. Install / build
**Android Studio:** open this folder → Gradle sync → Run on a phone (Developer options + USB debugging enabled).

**GitHub Actions:** push the contents of this folder to a repository. `.github/workflows/build.yml` builds `ModbusPoll-debug.apk` and uploads it as an artifact (Actions → latest run → *Artifacts*). Pushing a tag such as `v0.1` also attaches the APK to a GitHub Release. Install the APK on the phone (allow "unknown sources").

Supported adapter chips (via *usb-serial-for-android*): **CH340/CH341, CP210x, FTDI, PL2303, CDC-ACM**.

## 3. Hardware
```
Phone ──OTG cable──> USB→RS485 adapter ──A/B──> device (A/+ , B/-) ──> ... (bus)
```
- Connect **A to A** and **B to B** (labels differ between vendors; if you only get timeouts, try swapping A/B).
- Add a 120 Ω termination resistor at both ends of long buses; share GND for noisy installations.
- Most adapters switch TX/RX direction automatically. If yours does not, enable **RTS direction control** in the Connect tab.
- On first connection Android asks for USB permission – accept it.

## 4. Connect tab
| Setting | Meaning |
|---|---|
| Baud / Data / Parity / Stop | Serial parameters – must match the slave (common: 9600 8N1 or 8E1) |
| Timeout ms | How long to wait for a reply |
| Retries | Re-send count on timeout/CRC error (Modbus exceptions are never retried) |
| Delay between frames ms | Bus silence before each request (≥ 3.5 characters) |
| RTS direction control | Toggle RTS around transmission for adapters without auto-direction |

Steps: **Scan USB devices → select adapter → Connect**. *Apply settings* changes the parameters while connected.

## 5. Poll tab (Modbus Poll layout)
The Poll tab follows the structure of *Modbus Poll* for Windows: every **poll** is one "window" with its own *Read/Write Definition*, and any number of polls run on **one bus** (different slave IDs and/or address ranges). The screen is organised so that the data table gets most of the space:

1. **Toolbar** (scrolls sideways): **▶ Start / ■ Stop** (selected poll), **Start all**, **Stop all**, **Setup…**, **✎ Write…**, **+ New** (new poll, starts as a copy of the selected one and opens Setup), **Reset counters**, **Delete**.
2. **Poll list** – one header line per poll, like the title bar of a Modbus Poll window, with **its own counters**:
   `Tx = 523: Err = 0: ID = 1: F = 03: SR = 1000ms: TO = 1000ms` plus the status (`OK 42ms`, `stopped`, or the last error such as `Timeout`). Tap a header to select that poll.
3. **Data table** of the selected poll: *Address | Value*, dense rows. Tap a coil / holding-register row to write it.

**Setup… (Read/Write Definition)** – name, Slave ID, Function (01 Read Coils, 02 Read Discrete Inputs, 03 Read Holding Registers, 04 Read Input Registers), Address, Quantity, **Scan rate**, **Timeout** and **Retries** (both per poll – a slow device can have 3000 ms while a fast one keeps 300 ms), Display (data type) and byte Order, *PLC addresses (base 1)*. A running poll is restarted when you press OK.

**Write…** – the *Write* dialog of Modbus Poll: choose the function **05 Write single coil · 15 Write multiple coils · 06 Write single register · 16 Write multiple registers** (a single register can also be written with FC16, as many devices require), then Slave ID, Address, Timeout, Value(s) (several values separated by comma or space; for registers also Type / Order; coils 1 / 0) and press **Send**. The dialog **stays open** and shows the **Result** (`✓ Response ok - FC16 1 register(s) from 100 (slave 3)` or `✗ Timeout`), so you can send again; the option *Close dialog on "Response ok"* closes it automatically. Opening the dialog by tapping a table row pre-fills slave ID, address, current value, type and order; opening it from the toolbar pre-fills slave ID and start address of the selected poll. Slave ID 0 sends a broadcast.

| Setup field | Meaning |
|---|---|
| Scan rate | Time between two requests of this poll |
| Timeout / Retries | Response timeout and re-send count for this poll (the Connect tab values are only defaults for scripts/writes) |
| Display / Order | How register values are shown – see [data types](#83-data-types--byte-order) |
| PLC addresses (base 1) | Address base 1 (PLC style) instead of 0 |

All polls share the connection: requests are sent one after another, so with many polls or short scan rates the real refresh time grows (the `ms` value of each poll shows its last response time).

> Example: read two float32 values from slave 1 → *+ New*, Function 03, Address 0, Quantity 4, Display F32, Order CDAB. Add a second poll for slave 2 (*+ New*, change Slave ID) and start both with **Start all**; each shows its own `Tx / Err` counters.

## 6. Traffic tab
Every frame sent (**TX**) and received (**RX**) in hex with millisecond timestamps. *Pause*, *Clear*, *Copy* (to clipboard). Useful for comparing with the device manual.

## 7. Workspaces (two separate files)
**Connect/Poll workspace** (Connect tab → *Save workspace… / Load workspace…*) stores the connection settings **all polls** (name, slave ID, FC, address, quantity, scan rate, timeout, retries, type, order) and the Write dialog form. File: `*.mbws.json`.

**Lua workspace** (Script tab → *Save Lua workspace… / Load…*) stores everything about scripting: the script open in the editor, **all saved scripts** and the **remembered values of script dialogs** (`ui.form`) and the settings of the **Connection panel**. File: `*.mblua.json`. *Reset settings* forgets the remembered dialog values.

The two files are independent – loading one never changes the other (a Poll workspace file cannot be loaded as a Lua workspace and vice-versa). Both are **autosaved** when you leave the app and restored on the next start. Scripts can also be saved individually (Script tab → *Save* / *Open*). Files can be stored anywhere the Android file picker allows (Downloads, Drive, Git …).
The USB connection itself is never restored automatically.

---

## 8. Lua scripting
**The Lua environment is separate from the normal workspace (Connect/Poll/Traffic tabs):** a script opens its own connection with `mb.connect{...}`, has its own baud rate, data format, timeouts and slave ID, and its own TX/RX trace (`mb.trace(true)`). A connection opened by the script is closed when it ends; a connection made with the **Connection panel** in the Script tab stays open. The Connect tab settings are never used or changed by scripts, and scripts are stored in their own Lua workspace file.

Scripts run on a background thread; `mb.*` calls block until the reply arrives. **Stop** aborts a script (even inside a tight loop). `input()` shows a dialog; `print()` writes to the console.

### 8.1 Quick start
```lua
mb.connect{ baud = 9600, format = "8N1", timeout = 800, retries = 2, id = 1 }   -- open the adapter (own connection)

local regs = mb.read(1, "h", 0, 3)          -- read 3 holding registers from slave 1
print(regs[1], regs[2], regs[3])            -- Lua tables are 1-based

mb.write(1, "h", 10, 1234)                  -- write one register (FC06)
mb.write(1, "h", 20, {1, 2, 3})             -- write several (FC16)
mb.write(1, "c", 5, true)                   -- write a coil (FC05)
sleep(500)                                  -- milliseconds
mb.expect(1, "h", 10, 1234)                 -- read back, raise an error if different
```
Lua basics you will need: `if … then … elseif … else … end`, `for i = 1, 10 do … end`, `while cond do … end`, `local x = 5`, `tonumber()`, `tostring()`, `string.format("%.2f", x)`, `table.concat(t, ", ")`, `#t` (length), `bit32.band / bor / bxor / lshift / rshift`, `os.date("%H:%M:%S")`.

### Connection control (separate Lua environment)
```lua
for _, d in ipairs(mb.devices()) do print(d.index, d.chip, d.id) end     -- 1  Ch34x  1A86:7523

mb.connect{ device = 1, baud = 19200, format = "8E1", id = 3 }           -- device: index | "VID:PID" | part of the name
local v = mb.read("h", 0, 2)          -- no unit given -> uses the selected ID (3)
mb.id(7)                              -- select another slave ID
mb.baud(9600)                         -- change baud rate on the fly
mb.format("8N1")                      -- data bits + parity + stop bits ("8N1", "8E1", "7O2", "8N2" ...)
mb.disconnect()
```
| Key | Values |
|---|---|
| `device` | adapter index from `mb.devices()`, `"1A86:7523"`, or text contained in the device name (default: first adapter) |
| `baud` | e.g. 1200 … 115200 |
| `format` | `"8N1"`, `"8E1"`, `"7O2"` … (data bits 5–8, parity N/E/O/M/S, stop bits 1/1.5/2) – or use `data`, `parity`, `stop` separately |
| `timeout` / `retries` / `delay` | ms to wait for a reply / re-send count / bus silence before each frame (ms) |
| `rts` | `true` = RTS direction control |
| `id` | default slave ID (0–247) used when a call omits the unit |

**Omitting the unit:** `mb.read`, `mb.write`, `mb.write_multi` and `mb.expect` accept the unit as first argument *or not*: `mb.read(1, "h", 0, 2)` and `mb.read("h", 0, 2)` (→ selected ID) are both valid. `mb.exception_status`, `mb.event_counter`, `mb.event_log`, `mb.slave_id` and `mb.device_id` also default to the selected ID when called without a unit.

**One adapter, one owner:** if the Connect tab is connected to the adapter, `mb.connect` fails with *"adapter is already in use by the Connect/Poll tabs"* (and vice-versa). With **two adapters** the Poll tab and a script can run at the same time on two different buses. Calling `mb.read`/`mb.write` before `mb.connect` raises an error with `kind == "notconnected"`; no adapter plugged in gives `kind == "nodevice"`.

### Graphical settings: the Connection panel
The Script tab has a **Connection panel** (tap the status line at the top): adapter, baud rate, data format, slave ID, timeout, retries, delay and RTS, with **Connect / Disconnect / Apply** buttons. These settings belong to the Lua environment only (independent of the Connect tab) and are saved in the Lua workspace.

- **`mb.connect()` without arguments** uses the panel settings; `mb.connect{ ... }` uses them as defaults and the keys you pass override them (`mb.connect{ baud = 19200 }`).
- If you already pressed **Connect** in the panel, `mb.connect()` keeps that connection and it stays open when the script ends. A connection opened by the script itself is closed at the end of the script.
- Changes made by a script (`mb.baud`, `mb.format`, `mb.id`, …) apply to the running connection; the status line shows the current values.

### Dialogs: `ui.form`, `ui.message`, `ui.confirm`
Scripts can open windows to ask for data or show results. `ui.form(title, fields, [options])` returns a table of the entered values (or `nil` if cancelled); the last values are remembered per script:
```lua
local cfg = ui.form("Test parameters", {
  { key = "start", label = "Start address", type = "number", default = 0 },
  { key = "order", label = "Float order", type = "choice", options = { "ABCD", "CDAB", "BADC", "DCBA" }, default = "ABCD" },
  { key = "raw",   label = "Print raw registers", type = "bool", default = false },
  { key = "note",  label = "Comment", type = "text", default = "" },
})
if not cfg then return end                       -- cancelled
print(cfg.start, cfg.order, cfg.raw, cfg.note)   -- numbers are Lua numbers, bool is true/false
```
`type` = `text` · `number` · `bool` · `choice` (needs `options`). `{ remember = false }` as third argument disables remembering (*Reset settings* in the Script tab clears all remembered values). `ui.message(text)` shows a message; `ui.confirm(text)` returns `true`/`false`; `input(prompt, default)` asks for one text value. Example: `examples/graphical_settings.lua`.

### 8.2 Addressing
Addresses are **zero-based**. The *area* argument selects the table:

| area | Table | Read FC | Write FC |
|---|---|---|---|
| `"h"` | Holding registers | 03 | 06 / 16 |
| `"i"` | Input registers | 04 | – |
| `"c"` | Coils | 01 | 05 / 15 |
| `"d"` | Discrete inputs | 02 | – |

If you omit the area, `"h"` is used: `mb.write(1, 100, 7)` ≡ `mb.write(1, "h", 100, 7)`.
Coil/discrete reads return a table of `true`/`false`.

### 8.3 Data types & byte order
Optional arguments after the address: **`type`** and **`order`**.

| type | Registers | Result |
|---|---|---|
| `u16` (default) | 1 | unsigned 0…65535 |
| `s16` | 1 | signed |
| `hex` | 1 | string like `"1A2B"` |
| `bin` | 1 | 16-char binary string |
| `u32` / `s32` | 2 | 32-bit integer |
| `f32` | 2 | IEEE-754 float |
| `u64` / `s64` | 4 | 64-bit integer (u64 exact to 2^53 in Lua) |
| `f64` | 4 | double |
| `str` | n | ASCII text (2 chars per register) |

In `mb.read(unit, area, addr, qty, type, order)`, **`qty` counts values of that type**, not registers: `mb.read(1,"h",0,3,"f32")` reads 3 floats = 6 registers. For `str`, `qty` is the number of characters.

#### Reading floats – all four orders
Devices disagree on how a 32-bit value is split into two 16-bit registers. For a value with bytes `A B C D` (A = most significant):

| order | Name | Register 1 | Register 2 | Example: 1.5 (`3F C0 00 00`) | Example: 123.456 (`42 F6 E9 79`) |
|---|---|---|---|---|---|
| `ABCD` | big-endian (default) | `AB` | `CD` | `3FC0 0000` | `42F6 E979` |
| `CDAB` | word-swapped | `CD` | `AB` | `0000 3FC0` | `E979 42F6` |
| `BADC` | byte-swapped | `BA` | `DC` | `C03F 0000` | `F642 79E9` |
| `DCBA` | little-endian | `DC` | `BA` | `0000 C03F` | `79E9 F642` |

```lua
-- one float, default order (ABCD)
local t = mb.read(1, "h", 0, 1, "f32")[1]

-- the same float with each order
local a = mb.read(1, "h", 0, 1, "f32", "ABCD")[1]
local b = mb.read(1, "h", 0, 1, "f32", "CDAB")[1]
local c = mb.read(1, "h", 0, 1, "f32", "BADC")[1]
local d = mb.read(1, "h", 0, 1, "f32", "DCBA")[1]

-- three floats in a row (6 registers), word-swapped device
local v = mb.read(1, "h", 0, 3, "f32", "CDAB")
print(v[1], v[2], v[3])

-- write a float
mb.write(1, "h", 10, 3.14, "f32", "CDAB")
```
**Finding the correct order for an unknown device:** know a value you expect (e.g. the display shows 123.456) and run `examples/float_formats.lua`; the order that prints the right number is yours. You can also look at the raw registers with `mb.read(1,"h",0,2)` and compare with the table above (`42F6 E979` → `ABCD`, `E979 42F6` → `CDAB`, …). The same orders apply to `u32`, `s32`, `u64`, `s64`, `f64`.

More examples:
```lua
local n  = mb.read(1, "h", 100, 1, "u32", "CDAB")[1]    -- unsigned 32-bit counter
local t  = mb.read(1, "i", 0, 1, "s16")[1] / 10          -- temperature in 0.1 °C units
local sn = mb.read(1, "h", 200, 8, "str")[1]             -- 8 characters (4 registers)
mb.write(1, "h", 300, "SN-1234", "str")                  -- write text
mb.write(1, "h", 400, 0x1A2B, "hex")
```

### 8.4 Error handling: success / timeout / exception
A bus call either **returns normally (success)** or **raises a Lua error**. The error is a table:

| Field | Meaning |
|---|---|
| `err.kind` | `"timeout"` no reply (after all retries) · `"exception"` slave returned a Modbus exception · `"crc"` · `"incomplete"` · `"mismatch"` (wrong unit/FC) · `"usb"` · `"range"` (quantity out of limits) · `"notconnected"` (no `mb.connect` yet) · `"nodevice"` (no adapter found) · `"error"` |
| `err.code` | Exception code when `kind == "exception"`: 1 Illegal Function, 2 Illegal Data Address, 3 Illegal Data Value, 4 Slave Device Failure, 5 Acknowledge, 6 Slave Busy, 8 Memory Parity Error, 10/11 Gateway |
| `err.msg` | Text (`tostring(err)` gives the same) |

**`mb.try(fn, ...)`** returns `status, value`:
```lua
local st, v = mb.try(mb.read, 1, "h", 0, 2)
if st == "ok" then
  print("success:", v[1], v[2])
elseif st == "timeout" then
  print("no response")
elseif st == "exception" then
  print("exception code", v.code, v.msg)
else
  print(st, v.msg)
end
```
or with **`pcall`**:
```lua
local ok, err = pcall(mb.write, 1, "h", 9999, 1)
if not ok then print(err.kind, err.code, tostring(err)) end
```
An uncaught error stops the script and is printed in the console.

### 8.5 Function reference
| Function | FC | Notes |
|---|---|---|
| `mb.devices()` → table of `{index,chip,name,id}` | – | list USB-serial adapters |
| `mb.connect{device,baud,format,data,parity,stop,timeout,retries,delay,rts,id}` | – | open the adapter; every key optional (`mb.connect(19200)` = baud only) |
| `mb.disconnect()` · `mb.connected()` | – | close / state |
| `mb.baud(n)` · `mb.format("8E1")` · `mb.id(n)` | – | change baud rate, data format (data bits + parity + stop bits) or default slave ID (also while connected); `mb.id()` returns the current ID |
| `mb.config{...}` | – | same keys as `mb.connect` (except `device`); may be called before or after connecting |
| `mb.settings()` · `mb.trace(bool)` | – | current settings table · print TX/RX hex frames in the console |
| `mb.read(unit,[area],addr,qty,[type],[order])` | 01 02 03 04 | returns a table |
| `mb.write(unit,[area],addr,value\|table,[type],[order])` | 05 06 15 16 | FC chosen automatically |
| `mb.write_multi(...)` | 15 16 | force "write multiple" even for one value |
| `mb.expect(unit,[area],addr,value\|table,[type],[order])` | – | read + compare, error on mismatch (floats compared with 1e-6 relative tolerance) |
| `mb.exception_status(unit)` | 07 | returns number |
| `mb.diag(unit,sub,[data])` | 08 | returns data word (`mb.diag(1,0,0xA537)` = echo test) |
| `mb.event_counter(unit)` | 11 | returns `status, count` |
| `mb.event_log(unit)` | 12 | `{status,count,messages,events}` |
| `mb.slave_id(unit)` | 17 | `{id,running,extra}` |
| `mb.mask_write(unit,addr,and,or)` | 22 | `new = (old AND and) OR (or AND NOT and)` |
| `mb.read_write(unit,raddr,rqty,waddr,{values})` | 23 | returns read registers |
| `mb.fifo(unit,addr)` | 24 | returns FIFO registers |
| `mb.device_id(unit,[code],[obj])` | 43/14 | `{[objectId]=string}`; code 1 basic, 2 regular, 3 extended, 4 single object |
| `mb.raw(unit,fc,{bytes})` | any | custom/vendor codes, FC20/21 – returns payload bytes |
| `mb.scan(from,to,[timeout])` | – | table of IDs that answered |
| `mb.try(fn,...)` | – | see error handling |
| `mb.crc16(t)` / `mb.hex(t)` | – | CRC of a byte table / `"01 03 …"` string |
| `sleep(ms)` `print(...)` `now()` `input(prompt,default)` | – | `now()` = ms epoch; `input` returns a string or `nil` if cancelled |

`unit = 0` sends a broadcast (no reply is awaited). Quantity limits: read 125 regs / 2000 bits, write 123 regs / 1968 coils.
Disabled for safety: `io`, `luajava`, `os.execute/remove/rename/exit`.

### 8.6 Recipes
All recipes assume the script has opened its bus first, e.g. `mb.connect{ baud = 9600, format = "8N1" }`.

**Change a device's slave ID and verify** (`examples/change_id.lua`)
```lua
local ID_REG = 100                                   -- from the device datasheet
local oldId, newId = 1, 7
mb.config{ timeout = 800, retries = 2 }
mb.write(oldId, "h", ID_REG, newId)
sleep(500)                                           -- some devices apply the ID after a delay / reboot
local st, v = mb.try(mb.read, newId, "h", ID_REG, 1)
if st == "ok" and v[1] == newId then print("ID changed") else error("verification failed: " .. tostring(v)) end
```

**Scan the bus**
```lua
local found = mb.scan(1, 247, 120)
print("devices:", table.concat(found, ", "))
```

**Log a value once per second for a minute**
```lua
for i = 1, 60 do
  local st, v = mb.try(mb.read, 1, "i", 0, 1, "s16")
  print(os.date("%H:%M:%S"), st == "ok" and v[1] / 10 or st)
  sleep(1000)
end
```

**Retry a flaky write up to 3 times**
```lua
local function write_ok(...)
  for try = 1, 3 do
    local st = mb.try(mb.write, ...)
    if st == "ok" then return true end
    sleep(200)
  end
  return false
end
print(write_ok(1, "h", 10, 55) and "written" or "failed")
```

**Set / clear one bit in a register**
```lua
local r = mb.read(1, "h", 10, 1)[1]
mb.write(1, "h", 10, bit32.bor(r, bit32.lshift(1, 3)))          -- set bit 3
mb.write(1, "h", 10, bit32.band(r, bit32.bnot(bit32.lshift(1, 3)))) -- clear bit 3
mb.mask_write(1, 10, 0xFFF7, 0x0008)                            -- or atomically with FC22
```

**Read device identification**
```lua
for id, s in pairs(mb.device_id(1)) do print(id, s) end
```

**Batch: re-address many devices** → `examples/scan_and_batch.lua`.
**All error cases** → `examples/error_handling.lua`. **Float orders** → `examples/float_formats.lua`.
Examples are available in the app under **Script → Examples**.

### 8.7 Formatting, bit fields & text lookups
Three helper libraries are built in (no `require` needed). They work on any number, e.g. values returned by `mb.read`.

**`fmt` – display / parse as hex, binary, decimal**

| Call | Result |
|---|---|
| `fmt.hex(2597)` | `"0x0A25"` (default 4 digits) · `fmt.hex(255, 2, "")` → `"FF"` · `fmt.hex(70000, 8)` → `"0x00011170"` · negatives are shown in two's complement (`fmt.hex(-1)` → `"0xFFFF"`) |
| `fmt.bin(5, 8)` | `"00000101"` (default 16 bits) · `fmt.bin(2597, 16, true)` → `"0000 1010 0010 0101"` (grouped) |
| `fmt.dec(7, 4)` | `"0007"` (zero padded) · `fmt.dec(-5)` → `"-5"` |
| `fmt.signed(65535, 16)` | `-1` – reinterpret an unsigned value as signed (`fmt.signed(v, 32)` for 32-bit) |
| `fmt.parse("0x1F")` | `31` – also `"0b0001 0010"` and `"42"`; returns `nil` if invalid |

Reading directly as text is also possible: `mb.read(1,"h",0,1,"hex")` → `{"0A25"}` and `"bin"` → 16-character strings (16-bit values only; `fmt` works for any size, e.g. `fmt.hex(mb.read(1,"h",0,1,"u32")[1], 8)`).

**`bits` – mask, shift, fields**

| Call | Meaning |
|---|---|
| `bits.get(v, pos, width)` | extract a field: `(v >> pos) & mask` (width defaults to 1) |
| `bits.test(v, pos)` | `true` if the bit is set |
| `bits.set(v, pos, width, value)` | replace a field and return the new number |
| `bits.on(v,pos)` / `bits.off(v,pos)` / `bits.toggle(v,pos)` | single bit helpers |
| `bits.shl(v,n)` / `bits.shr(v,n)` | shifts (also `bit32.band/bor/bxor/bnot/lshift/rshift`) |
| `bits.u32(hi, lo)` / `bits.split32(v)` | combine two 16-bit registers into 32 bits and back (returns `hi, lo`) |
| `bits.names(v, {[0]="Ready",[3]="Alarm"}, ", ")` | text of every set bit → `"Ready, Alarm"` (without the separator argument it returns a table) |
| `bits.unpack(v, spec)` / `bits.pack(spec, t, v)` | decode / encode a whole register described by `{{"mode",0,2},{"enable",2,1},{"speed",8,8}}` – `pack` only changes the fields present in `t` |

Bit operations work on up to **32 bits** (use `u32`/`s32` types for 32-bit registers; 64-bit values are not supported by the bit functions).

**`enum` – number ↔ text lookup (both directions)**
```lua
local Mode = enum.new{ [0] = "Off", [1] = "Manual", [2] = "Auto" }   -- or enum.new{ Off = 0, Manual = 1, Auto = 2 }
print(Mode:name(1))                 --> "Manual"
print(Mode:name(9))                 --> "unknown(9)"   (or Mode:name(9, "?") / enum.new(map, "?") for a custom fallback)
print(Mode:value("auto"))           --> 2              (case-insensitive, nil if unknown)
mb.write(1, "h", 100, Mode:value("Auto"))
for _, e in ipairs(Mode:list()) do print(e.value, e.name) end
```

**Putting it together** (`examples/formatting_and_lookup.lua`):
```lua
local status = mb.read(1, "h", 0, 1)[1]                              -- 0x0A25
print(fmt.hex(status), fmt.bin(status, 16, true), fmt.dec(status))   -- 0x0A25  0000 1010 0010 0101  2597
local mode  = bits.get(status, 0, 2)                                 -- 1
local speed = bits.get(status, 8, 8)                                 -- 10
print(enum.new{[0]="Off",[1]="Manual",[2]="Auto"}:name(mode), speed) -- Manual  10
print(bits.names(status, {[0]="Ready",[2]="Fan",[3]="Alarm"}, ", ")) -- Ready, Fan
mb.write(1, "h", 0, bits.set(status, 8, 8, 50))                      -- set speed field to 50, keep other bits
```

---

## 9. Supported function codes
01, 02, 03, 04, 05, 06, 07, 08, 11, 12, 15, 16, 17, 22, 23, 24, 43/14, and **any other code** through `mb.raw`. Responses of variable length (FC43, custom codes) end on line silence + CRC check. Modbus RTU only (no TCP/ASCII yet).

## 10. Troubleshooting
| Symptom | Likely cause / fix |
|---|---|
| No device in the list | OTG not supported/enabled, bad cable, chip not supported; unplug/replug and press *Scan* |
| `timeout` on every request | Wrong baud/parity/stop, wrong slave ID, A/B swapped, no termination, adapter needs *RTS direction control* |
| Many `crc` errors | Noise, wrong parity, bad ground/termination, delay too small (raise *Delay between frames*) |
| `exception 1/2/3` | Function / address / value not supported by that device – check the register map |
| Float shows nonsense | Wrong byte order – see [8.3](#83-data-types--byte-order) |
| Addresses off by one | Toggle *base 1* (some manuals count from 1, e.g. 40001) |
| Script: "adapter is already in use by …" | The Connect tab (or another script) holds the adapter – press *Disconnect* there or use a second adapter |
| Script never stops | Press **Stop**; it breaks loops within ~1000 Lua instructions |
