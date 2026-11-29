mb.connect{ baud = 9600, format = "8N1", id = 1 }   -- the Lua environment opens its own connection (separate from the Connect/Poll tabs)
local f = mb.read(1, "h", 0, 2, "f32", "CDAB")      -- two float32 values (4 registers), word-swapped
print("floats:", f[1], f[2])
mb.write(1, "h", 10, 3.14, "f32")                    -- write a float32 (FC16 chosen automatically)
mb.write(1, "h", 20, "SN-1234", "str")               -- write a string
print(mb.read(1, "h", 20, 7, "str")[1])
print(mb.hex(mb.raw(1, 7, {})))                      -- raw FC07 request
local id = mb.device_id(1); for k, v in pairs(id) do print(k, v) end
