mb.connect{ baud = 9600, format = "8N1", id = 1 }   -- the Lua environment opens its own connection (separate from the Connect/Poll tabs)
-- Find the right byte order for a float32: read the same 2 registers in all 4 orders
local raw = mb.read(1, "h", 0, 2)                      -- raw registers, for reference
print(string.format("raw regs: %04X %04X", raw[1], raw[2]))

for _, order in ipairs{"ABCD", "CDAB", "BADC", "DCBA"} do
  local v = mb.read(1, "h", 0, 1, "f32", order)[1]      -- qty counts VALUES: 1 float = 2 registers
  print(order, v)
end
-- The line that prints a sensible number (e.g. 123.456) is your device's order.
