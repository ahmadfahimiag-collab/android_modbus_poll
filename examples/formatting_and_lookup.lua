mb.connect{ baud = 9600, format = "8N1", id = 1 }   -- the Lua environment opens its own connection (separate from the Connect/Poll tabs)
-- Display formats, mask/shift fields, and number <-> text lookups
local status = mb.read(1, "h", 0, 1)[1]                    -- e.g. 0x0A25 = 2597

-- 1) display as hex / bin / dec
print(fmt.hex(status), fmt.bin(status, 16, true), fmt.dec(status))   -- 0x0A25  0000 1010 0010 0101  2597

-- 2) mask + shift: bits 0-1 = mode, bit 2 = enable, bits 8-15 = speed
local mode  = bits.get(status, 0, 2)                       -- (status >> 0) & 0b11
local on    = bits.test(status, 2)
local speed = bits.get(status, 8, 8)
print("mode", mode, "enable", on, "speed", speed)

-- 3) number -> text and text -> number
local Mode = enum.new{ [0] = "Off", [1] = "Manual", [2] = "Auto", [3] = "Test" }
print("mode text:", Mode:name(mode))                       -- "Manual"
mb.write(1, "h", 1, Mode:value("Auto"))                    -- write 2 by name (case-insensitive)

-- 4) names of the bits that are set
local FLAGS = { [0] = "Ready", [1] = "Running", [3] = "Alarm", [7] = "Overheat" }
print("flags:", bits.names(status, FLAGS, ", "))

-- 5) decode / encode a whole register described by a field list
local SPEC = { {"mode", 0, 2}, {"enable", 2, 1}, {"speed", 8, 8} }   -- {name, first bit, width}
local f = bits.unpack(status, SPEC)
print(f.mode, f.enable, f.speed)
mb.write(1, "h", 0, bits.pack(SPEC, { mode = 2, speed = 50 }, status))  -- change only these fields

-- 6) accept hex / binary / decimal typed by the user
local v = fmt.parse(input("Value (0x1F, 0b1010 or decimal)", "0x10"))
print("parsed:", v, fmt.hex(v))
