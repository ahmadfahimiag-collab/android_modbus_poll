mb.connect{ baud = 9600, format = "8N1", id = 1 }   -- the Lua environment opens its own connection (separate from the Connect/Poll tabs)
-- How to tell success / timeout / Modbus exception apart
local st, v = mb.try(mb.read, 1, "h", 0, 2)

if st == "ok" then
  print("success:", v[1], v[2])
elseif st == "timeout" then
  print("no response from slave")
elseif st == "exception" then
  print("slave returned exception code", v.code, "-", v.msg)   -- e.g. 2 = Illegal Data Address
else
  print("other error:", st, v.msg)                             -- crc, incomplete, mismatch, usb, range, error
end

-- Same thing with plain pcall (the error is a table with .kind / .code / .msg)
local ok, err = pcall(mb.write, 1, "h", 9999, 1)
if not ok then print("write failed:", err.kind, err.code, tostring(err)) end
