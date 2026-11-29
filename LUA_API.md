# Lua API

Addresses are zero-based. `area`: `"h"` Holding (FC03/06/16) · `"i"` Input (FC04) · `"c"` Coil (FC01/05/15) · `"d"` Discrete input (FC02).
If `area` is omitted, `h` is assumed: `mb.write(1,100,7)` is the same as `mb.write(1,"h",100,7)`.

## Data types (`type`) and byte order (`order`)
type: `u16 s16 hex bin u32 s32 f32 u64 s64 f64 str` — order: `ABCD` (big-endian) · `CDAB` (word-swap) · `BADC` (byte-swap) · `DCBA` (little-endian).
In `read`, `qty` is the number of **values** of that type (e.g. 2 floats = 4 registers); for `str` it is the number of characters.

## Functions
| Function | FC |
|---|---|
| `mb.devices()` · `mb.connect{device,baud,format,data,parity,stop,timeout,retries,delay,rts,id}` · `mb.disconnect()` · `mb.connected()` | – |
| `mb.baud(n)` · `mb.format("8E1")` · `mb.id(n)` · `mb.settings()` · `mb.trace(bool)` | – |
| `mb.config{...}` (same keys, no `device`) | – |
| `mb.read(unit,[area],addr,qty,[type],[order])` → table | 01 02 03 04 |
| `mb.write(unit,[area],addr,value\|table,[type],[order])` | 05 06 15 16 (automatic) |
| `mb.write_multi(...)` force FC15/FC16 | 15 16 |
| `mb.expect(unit,[area],addr,value\|table,[type],[order])` read and compare; raises an error on mismatch | – |
| `mb.exception_status(unit)` | 07 |
| `mb.diag(unit,sub,[data])` | 08 |
| `mb.event_counter(unit)` → status,count | 11 |
| `mb.event_log(unit)` → {status,count,messages,events} | 12 |
| `mb.slave_id(unit)` → {id,running,extra} | 17 |
| `mb.mask_write(unit,addr,and,or)` | 22 |
| `mb.read_write(unit,raddr,rqty,waddr,{values})` | 23 |
| `mb.fifo(unit,addr)` | 24 |
| `mb.device_id(unit,[code],[obj])` → {[id]=string} | 43/14 |
| `mb.raw(unit,fc,{bytes})` → table (any function code, incl. 20/21 and vendor-specific) | any |
| `mb.scan(from,to,[timeout])` → table of IDs | – |
| `mb.try(fn,...)` → status, value (see below) | – |
| `mb.crc16(t)`, `mb.hex(t)` | – |
| `sleep(ms)`, `print(...)`, `now()`, `input(prompt,default)` | – |

`unit = 0` is a broadcast (no response is awaited). Standard Lua libraries (`string`, `table`, `math`, `bit32`, `os.time/clock`) are available; `io`, `luajava` and `os.execute` are disabled.

## Response status: success / timeout / exception
Every `mb.*` call that talks to the bus either **returns normally (success)** or **raises a Lua error**.
The error is a table:

| field | meaning |
|---|---|
| `err.kind` | `"timeout"` no response (after all retries) · `"exception"` slave answered with a Modbus exception · `"crc"` bad CRC · `"incomplete"` truncated frame · `"mismatch"` wrong unit/FC in reply · `"usb"` adapter/USB error · `"range"` quantity out of Modbus limits · `"error"` anything else |
| `err.code` | Modbus exception code (only for `kind == "exception"`): 1 Illegal Function, 2 Illegal Data Address, 3 Illegal Data Value, 4 Slave Device Failure, 5 Acknowledge, 6 Slave Busy, 8 Memory Parity Error, 10/11 Gateway errors |
| `err.msg` | human-readable text (`tostring(err)` and `"text"..err` also give this) |

**Option 1 – `mb.try` (recommended):** returns the status string first.
```lua
local st, v = mb.try(mb.read, 1, "h", 0, 2)
if st == "ok" then print(v[1], v[2])
elseif st == "timeout" then print("no response")
elseif st == "exception" then print("exception code", v.code)
else print(st, v.msg) end
```
**Option 2 – `pcall`:**
```lua
local ok, res = pcall(mb.write, 1, "h", 100, 7)
if not ok then print(res.kind, res.code) end
```
An uncaught error stops the script and is printed in the console. `retries` (see `mb.config`) are applied before a `timeout` is reported; slave exceptions are never retried.

## Formatting, bit fields, lookups (built in)
`fmt.hex(v,[digits],[prefix])` · `fmt.bin(v,[bits],[group])` · `fmt.dec(v,[digits])` · `fmt.signed(v,[bits])` · `fmt.parse("0x1F"|"0b101"|"42")`
`bits.get(v,pos,[width])` · `bits.test(v,pos)` · `bits.set(v,pos,width,val)` · `bits.on/off/toggle(v,pos)` · `bits.shl/shr(v,n)` · `bits.u32(hi,lo)` · `bits.split32(v)` · `bits.names(v,map,[sep])` · `bits.unpack(v,spec)` · `bits.pack(spec,t,[v])`
`enum.new(map,[default])` → `e:name(n,[fallback])` · `e:value(text)` · `e:list()`
See README section 8.7.

## Separate Lua environment
Scripts do **not** use the Connect/Poll tab connection. Call `mb.connect{...}` first (adapter, baud, `format = "8N1"`, `id`), then `mb.read/mb.write`. The unit may be omitted (`mb.read("h",0,2)`) to use the selected ID. The adapter is released at the end of the script. One adapter can have only one owner (Connect tab or script). Extra error kinds: `notconnected`, `nodevice`. See README.

## Graphical settings and dialogs
**Connection panel** (Script tab): adapter, baud, data format, slave ID, timeout, retries, delay, RTS + Connect/Disconnect/Apply. `mb.connect()` (no arguments) uses these settings; `mb.connect{...}` overrides single keys; an existing panel connection is kept and stays open after the script.
**Dialogs:** `ui.form(title, {{key=,label=,type="text"|"number"|"bool"|"choice",default=,options={}},...}, {remember=true})` → table | nil · `ui.message(text)` · `ui.confirm(text)` → bool · `input(prompt, default)`.
Scripts and remembered dialog values live in the Lua workspace file (`*.mblua.json`), separate from the Connect/Poll workspace. The same documentation is available in the app (Help tab).
