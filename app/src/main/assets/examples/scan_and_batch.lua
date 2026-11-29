mb.connect{ baud = 9600, format = "8N1", id = 1 }   -- the Lua environment opens its own connection (separate from the Connect/Poll tabs)
-- Scan the bus, then re-address every device that answers (IDs must be unique on the bus)
local found = mb.scan(1, 247, 120)
print("found:", table.concat(found, ", "))

for i, id in ipairs(found) do
  local newId = 10 + i
  local st, err = mb.try(mb.write, id, "h", 100, newId)
  if st == "ok" then
    sleep(300)
    mb.expect(newId, "h", 100, newId)
    print(("device %d -> %d OK"):format(id, newId))
  else
    print(("device %d FAILED (%s): %s"):format(id, st, err))
  end
end
