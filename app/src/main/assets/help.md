# Modbus Poll – Lua help (shown in the Help tab; tap a section to open it, "Insert into script" copies an example into the editor)

## Quick start
Scripts are written in Lua 5.2 (LuaJ). The Lua environment is separate from the Connect/Poll tabs: a script opens its own connection, uses its own settings and releases the adapter when it ends. Tap Run in the Script tab; Stop aborts a running script.
```lua
mb.connect{ baud = 9600, format = "8N1", id = 1 }   -- open the adapter
local regs = mb.read("h", 0, 3)                      -- read 3 holding registers from slave 1
print(regs[1], regs[2], regs[3])                     -- Lua tables start at index 1
mb.write("h", 10, 1234)                              -- write one register (FC06)
mb.disconnect()                                      -- optional: also done automatically at the end
```

## Lua syntax: comments, variables, types
Use local for variables. Lua has these types: nil, boolean, number, string, table, function. All numbers are floating point (integers print without a decimal point).
```lua
-- single line comment
--[[ multi-line
     comment ]]
local speed = 1500          -- number
local name  = "Pump 1"      -- string ('single' quotes work too)
local ok    = true          -- boolean
local nothing = nil         -- "no value"
print(type(speed), type(name), type(ok), type(nothing))   -- number string boolean nil
local a, b = 1, 2           -- several at once
a, b = b, a                 -- swap
```

## Lua syntax: operators
Arithmetic + - * / % ^ (power), concatenation .. (two dots), comparison == ~= < <= > >= (note: not-equal is ~=), logic and / or / not, length #. Lua 5.2 has no // and no & | ~ operators: use math.floor(a / b) and the bit32 library (bit32.band, bor, bxor, bnot, lshift, rshift).
```lua
print(7 / 2, 7 % 2, 2 ^ 10, math.floor(7 / 2))   -- 3.5  1  1024  3
print("Temp: " .. 21.5 .. " C")                  -- Temp: 21.5 C
print(10 > 5 and "yes" or "no")                  -- yes  (a ternary-style idiom)
print(bit32.band(0x1234, 0xFF), bit32.rshift(0x80, 4))   -- 52  8
local t = {1, 2, 3}; print(#t)                   -- 3
```

## Lua syntax: if, loops
Blocks end with end. Numeric for: for i = first, last, step. Use break to leave a loop.
```lua
local x = 7
if x > 10 then print("big") elseif x > 5 then print("medium") else print("small") end

for i = 1, 5 do print(i) end            -- 1 2 3 4 5
for i = 10, 0, -5 do print(i) end       -- 10 5 0
local t = {"a", "b", "c"}
for i, v in ipairs(t) do print(i, v) end                -- list (in order)
for k, v in pairs({x = 1, y = 2}) do print(k, v) end    -- dictionary (any order)

local n = 0
while n < 3 do n = n + 1 end
repeat n = n - 1 until n == 0           -- runs at least once
```

## Lua syntax: functions
Functions are values. They can return several results, take any number of arguments (...) and remember variables around them (closures).
```lua
local function add(a, b) return a + b end
print(add(2, 3))                         -- 5

local function minmax(t)                 -- multiple results
  local lo, hi = t[1], t[1]
  for _, v in ipairs(t) do lo = math.min(lo, v); hi = math.max(hi, v) end
  return lo, hi
end
local lo, hi = minmax({4, 9, 2})         -- 2  9

local function sum(...)                  -- variable arguments
  local s = 0
  for _, v in ipairs({...}) do s = s + v end
  return s
end
print(sum(1, 2, 3, 4))                   -- 10

local function counter()                 -- closure
  local c = 0
  return function() c = c + 1; return c end
end
local next_id = counter(); print(next_id(), next_id())   -- 1  2
```

## Lua syntax: tables (lists and dictionaries)
A table is the only data structure: a list (index 1, 2, 3 …), a dictionary (key = value) or both.
```lua
local list = {10, 20, 30}
table.insert(list, 40)                   -- append
table.insert(list, 1, 5)                 -- insert at position 1
table.remove(list)                       -- remove last
table.sort(list, function(a, b) return a > b end)    -- sort descending
print(#list, table.concat(list, ", "))

local dev = { id = 3, name = "Meter", regs = {0, 1, 2} }
dev.baud = 9600                          -- add a field
print(dev.id, dev["name"], dev.regs[2])  -- 3  Meter  1
dev.name = nil                           -- delete a field
```

## Lua syntax: strings
Strings are immutable. Use .. to join, # for the length, string.format for formatting (use fmt.hex for hex of large numbers) and the s:method() style for helpers.
```lua
local s = "Hello Modbus"
print(#s, s:upper(), s:lower(), s:sub(1, 5), s:rep(2, "-"))
print(string.format("%d regs, %.2f V, %5s|%-5s|%04d", 12, 230.456, "ab", "cd", 42))
print(s:find("Mod"))                     -- 7  9   (start, end)
print(s:gsub("o", "0"))                  -- Hell0 M0dbus  2
for word in ("a,b,c"):gmatch("[^,]+") do print(word) end
print(tonumber("42"), tonumber("1F", 16), tonumber("abc"), tostring(12))   -- 42 31 nil 12
print(os.date("%H:%M:%S"), os.time())    -- clock time, seconds since 1970
```

## Lua syntax: math and errors
math: floor, ceil, abs, min, max, sqrt, pow via ^, random, pi, huge. Errors: error("text") raises one, pcall(f, ...) catches it, assert(cond, "text") raises when cond is false.
```lua
print(math.floor(3.7), math.ceil(3.2), math.abs(-5), math.max(1, 9), math.sqrt(16), math.pi)
math.randomseed(os.time()); print(math.random(1, 100))

local ok, err = pcall(function() error("boom") end)
print(ok, err)                           -- false  ...boom
local v = assert(tonumber("12"), "not a number")   -- 12
```

## Connecting (separate Lua environment)
Functions: mb.devices() lists adapters, mb.connect{...} opens one, mb.disconnect(), mb.connected(), mb.baud(n), mb.format("8E1"), mb.id(n), mb.config{...}, mb.settings(), mb.trace(true/false).
connect keys (all optional): device (index, "VID:PID" or part of the name), baud, format ("8N1", "8E1", "7O2" …) or data/parity/stop, timeout (ms), retries, delay (ms between frames), rts (true = RTS direction control), id (default slave ID 0-247).
The Connect/Poll tabs and a script cannot use the same adapter at once (error "adapter is already in use"); with two adapters both can run together. Connection settings can also be entered graphically in the Connection panel of the Script tab (next section).
```lua
for _, d in ipairs(mb.devices()) do print(d.index, d.chip, d.id) end

mb.connect{ device = 1, baud = 19200, format = "8E1", id = 3, timeout = 800, retries = 2 }
print(mb.read("h", 0, 1)[1])     -- unit omitted -> uses the selected ID (3)
mb.id(7)                         -- change the default slave ID
mb.baud(9600)                    -- change baud rate on the fly
mb.format("8N1")                 -- change data bits / parity / stop bits
mb.trace(true)                   -- print TX/RX frames in the console
local s = mb.settings(); print(s.baud, s.format, s.id)
mb.disconnect()
```

## Script connection panel (graphical settings)
The Script tab has a Connection panel (tap the status line at the top to expand it): choose the USB adapter, baud rate, data format, slave ID, timeout, retries, delay and RTS, then tap Connect, Disconnect or Apply. These settings belong to the Lua environment only (they are separate from the Connect tab) and are saved in the Lua workspace.
A script uses them whenever it calls mb.connect() without arguments, and as defaults for mb.connect{...}: keys you pass in the call override the panel. If you already tapped Connect in the panel, mb.connect() simply keeps that connection, and the connection stays open when the script ends. A connection opened by the script itself is closed when the script ends.
```lua
-- 1) choose adapter / baud / format / ID in the Connection panel, then run:
mb.connect()                          -- uses the panel settings (or keeps the existing connection)
print(mb.read("h", 0, 2)[1])          -- unit omitted -> the slave ID from the panel

mb.disconnect()
mb.connect{ baud = 19200 }            -- panel settings, but with 19200 baud
```

## Dialogs: ui.form, ui.message, ui.confirm, input
Scripts can show windows to ask for data or to display results. ui.form(title, fields, options) shows your own dialog and returns a table with the entered values (nil if cancelled). Field types: text, number, bool, choice (with options = {...}). The last values are remembered per script (options.remember = false disables it; "Reset settings" in the Script tab clears them). ui.message(text) shows a message, ui.confirm(text) returns true/false, input(prompt, default) asks for one text value.
```lua
local cfg = ui.form("Test parameters", {
  { key = "start", label = "Start address", type = "number", default = 0 },
  { key = "count", label = "Quantity",      type = "number", default = 2 },
  { key = "order", label = "Float order",   type = "choice", options = { "ABCD", "CDAB", "BADC", "DCBA" }, default = "ABCD" },
  { key = "raw",   label = "Print raw registers", type = "bool", default = false },
})
if not cfg then print("cancelled"); return end
mb.connect()
local v = mb.read("h", cfg.start, cfg.count, "f32", cfg.order)
for i, x in ipairs(v) do print(i, x) end
if cfg.raw then print(table.concat(mb.read("h", cfg.start, cfg.count * 2), " ")) end
ui.message("Reading finished")
if ui.confirm("Write test value?") then mb.write("h", 10, 1) end
```

## Reading and writing
mb.read([unit], [area], addr, qty, [type], [order]) returns a table. mb.write([unit], [area], addr, value or table, [type], [order]) picks FC05/06/15/16 automatically; mb.write_multi forces FC15/FC16; mb.expect reads back and raises an error if the value differs.
Addresses are zero-based. Area: "h" holding (FC03/06/16), "i" input (FC04), "c" coil (FC01/05/15), "d" discrete input (FC02). If the area is omitted, "h" is used; if the unit is omitted, the selected ID is used.
```lua
mb.connect{ baud = 9600, format = "8N1" }
local h = mb.read(1, "h", 0, 4)            -- 4 holding registers, slave 1
local i = mb.read("i", 0, 2)               -- 2 input registers, selected ID
local c = mb.read("c", 0, 8)               -- 8 coils -> {true, false, ...}
mb.write(1, "h", 100, 7)                   -- FC06
mb.write(1, "h", 200, {1, 2, 3})           -- FC16
mb.write(1, "c", 5, true)                  -- FC05
mb.write_multi(1, "h", 300, 42)            -- force FC16 even for one value
mb.expect(1, "h", 100, 7)                  -- error if the register is not 7
```

## Data types and byte order
Type (4th/5th argument after the address): u16 (default), s16, hex, bin, u32, s32, f32, u64, s64, f64, str. In mb.read the quantity counts VALUES of that type (3 floats = 6 registers); for str it is the number of characters.
Byte order for multi-register values: ABCD (big-endian), CDAB (word swap), BADC (byte swap), DCBA (little-endian). Example: 1.5 is 3FC0 0000 in ABCD, 0000 3FC0 in CDAB, C03F 0000 in BADC, 0000 C03F in DCBA.
```lua
local f1 = mb.read(1, "h", 0, 1, "f32")[1]                -- one float, ABCD
local f2 = mb.read(1, "h", 0, 3, "f32", "CDAB")           -- three floats, word-swapped
local n  = mb.read(1, "h", 100, 1, "u32", "CDAB")[1]      -- unsigned 32-bit
local t  = mb.read(1, "i", 0, 1, "s16")[1] / 10           -- signed, 0.1 degree units
local sn = mb.read(1, "h", 200, 8, "str")[1]              -- 8 ASCII characters
mb.write(1, "h", 10, 3.14, "f32", "CDAB")                 -- write a float
mb.write(1, "h", 300, "SN-1234", "str")                   -- write text

-- find the byte order of an unknown device: the right line shows the expected value
for _, o in ipairs{"ABCD", "CDAB", "BADC", "DCBA"} do
  print(o, mb.read(1, "h", 0, 1, "f32", o)[1])
end
```

## Error handling
A bus call returns normally on success or raises an error table: kind = "timeout" (no reply after all retries), "exception" (slave exception, see code), "crc", "incomplete", "mismatch", "usb", "range", "notconnected", "nodevice" or "error". code = Modbus exception code (1 illegal function, 2 illegal address, 3 illegal value, 4 device failure, 5 acknowledge, 6 busy). msg = text. mb.try(f, ...) returns status, value: status is "ok" or the kind; value is the result or the error table.
```lua
local st, v = mb.try(mb.read, 1, "h", 0, 2)
if st == "ok" then
  print("success", v[1], v[2])
elseif st == "timeout" then
  print("no response")
elseif st == "exception" then
  print("exception code", v.code, v.msg)
else
  print(st, v.msg)
end

local ok, err = pcall(mb.write, 1, "h", 9999, 1)       -- plain pcall also works
if not ok then print(err.kind, err.code, tostring(err)) end
```

## Other function codes
FC07 mb.exception_status(unit), FC08 mb.diag(unit, sub, data), FC11 mb.event_counter(unit), FC12 mb.event_log(unit), FC17 mb.slave_id(unit), FC22 mb.mask_write(unit, addr, and, or), FC23 mb.read_write(unit, raddr, rqty, waddr, {values}), FC24 mb.fifo(unit, addr), FC43/14 mb.device_id(unit, code, obj), any code: mb.raw(unit, fc, {bytes}). mb.scan(from, to, timeout_ms) lists responding IDs. mb.crc16({bytes}) and mb.hex({bytes}) are utilities. Unit 0 is a broadcast (no reply).
```lua
print(mb.exception_status(1))
print(mb.diag(1, 0, 0xA537))                          -- echo test
for id, text in pairs(mb.device_id(1)) do print(id, text) end
mb.mask_write(1, 10, 0xFFF7, 0x0008)                  -- set bit 3 atomically
print(table.concat(mb.read_write(1, 0, 2, 10, {1, 2}), " "))
print(mb.hex(mb.raw(1, 7, {})))                       -- raw FC07
print(table.concat(mb.scan(1, 20, 120), ", "))        -- who answers on IDs 1-20?
```

## Formatting, bits and lookups
fmt: fmt.hex(v, digits, prefix), fmt.bin(v, bits, group), fmt.dec(v, digits), fmt.signed(v, bits), fmt.parse("0x1F" or "0b101" or "42").
bits: bits.get(v, pos, width), bits.test(v, pos), bits.set(v, pos, width, val), bits.on/off/toggle(v, pos), bits.shl/shr(v, n), bits.u32(hi, lo), bits.split32(v), bits.names(v, map, sep), bits.unpack(v, spec), bits.pack(spec, t, v). Bit functions work on up to 32 bits.
enum: enum.new(map, default) returns e with e:name(number), e:value(text), e:list().
```lua
local v = 0x0A25
print(fmt.hex(v), fmt.bin(v, 16, true), fmt.dec(v, 6))      -- 0x0A25  0000 1010 0010 0101  002597
print(bits.get(v, 8, 8), bits.test(v, 2))                    -- 10  true   (field and bit)
print(bits.set(v, 8, 8, 50))                                 -- change the high byte only
print(bits.names(v, {[0]="Ready", [2]="Fan", [3]="Alarm"}, ", "))   -- Ready, Fan
local SPEC = { {"mode", 0, 2}, {"enable", 2, 1}, {"speed", 8, 8} } -- {name, first bit, width}
local f = bits.unpack(v, SPEC); print(f.mode, f.enable, f.speed)
print(bits.pack(SPEC, { mode = 2, speed = 50 }, v))
local Mode = enum.new{ [0] = "Off", [1] = "Manual", [2] = "Auto" }
print(Mode:name(1), Mode:value("auto"), Mode:name(9))        -- Manual  2  unknown(9)
print(fmt.parse("0b0001 0010"), fmt.signed(65535, 16))       -- 18  -1
```

## Utilities
print(...) writes to the console, sleep(ms) waits, now() returns milliseconds, input(prompt, default) asks for text (nil if cancelled). Stop in the Script tab aborts a script, even inside a tight loop.
```lua
local t0 = now()
sleep(250)
print("elapsed ms:", now() - t0)
local name = input("Device name?", "Pump 1")
if name then print("Hello " .. name) end
```

## Recipes: change slave ID, scan, log, retry
All recipes need mb.connect first. Many devices apply a new ID only after a short delay or a restart.
```lua
-- change the slave ID and verify it
local ID_REG = 100                                   -- from the device datasheet
local oldId, newId = 1, 7
mb.connect{ baud = 9600, format = "8N1", timeout = 800, retries = 2 }
mb.write(oldId, "h", ID_REG, newId)
sleep(500)
local st, v = mb.try(mb.read, newId, "h", ID_REG, 1)
if st == "ok" and v[1] == newId then print("ID changed") else error("verification failed") end
```
```lua
-- log one value per second for a minute
mb.connect{ baud = 9600, format = "8N1", id = 1 }
for i = 1, 60 do
  local st, v = mb.try(mb.read, "i", 0, 1, "s16")
  print(os.date("%H:%M:%S"), st == "ok" and v[1] / 10 or st)
  sleep(1000)
end
```
```lua
-- retry a write up to 3 times
local function write_ok(...)
  for attempt = 1, 3 do
    if mb.try(mb.write, ...) == "ok" then return true end
    sleep(200)
  end
  return false
end
mb.connect{ baud = 9600, format = "8N1", id = 1 }
print(write_ok("h", 10, 55) and "written" or "failed")
```

## Poll tab: polls, setup and writing
The Poll tab works like Modbus Poll: any number of polls on the same bus, one header line per poll with its own counters (Tx = n: Err = n: ID = n: F = nn: SR = nnnms: TO = nnnms), and a large data table for the selected poll. Toolbar: Start/Stop, Start all, Stop all, Setup, Write, + New (copy of the selected poll), Reset counters, Delete.
Setup (Read/Write Definition): name, slave ID, function 01-04, address, quantity, scan rate, timeout and retries (each poll has its own), display type, byte order and PLC addresses (base 1). A running poll restarts when you press OK.
Write: tap a coil or holding-register row, or press Write in the toolbar. Choose FC05 single coil, FC15 multiple coils, FC06 single register or FC16 multiple registers (a single register can be written with FC16 too), then slave ID, address, timeout and value(s) separated by comma or space; for registers pick the type and byte order. Press Send: the dialog stays open and shows the result (Response ok or the error); "Close dialog on Response ok" closes it automatically. Slave ID 0 is a broadcast.

## Function index
mb.devices, mb.connect, mb.disconnect, mb.connected, mb.baud, mb.format, mb.id, mb.config, mb.settings, mb.trace
mb.read, mb.write, mb.write_multi, mb.expect, mb.try
mb.exception_status, mb.diag, mb.event_counter, mb.event_log, mb.slave_id, mb.mask_write, mb.read_write, mb.fifo, mb.device_id, mb.raw, mb.scan, mb.crc16, mb.hex
fmt.hex, fmt.bin, fmt.dec, fmt.signed, fmt.parse
bits.get, bits.test, bits.set, bits.on, bits.off, bits.toggle, bits.shl, bits.shr, bits.u32, bits.split32, bits.names, bits.unpack, bits.pack
enum.new (e:name, e:value, e:list)
ui.form, ui.message, ui.confirm
print, sleep, now, input
