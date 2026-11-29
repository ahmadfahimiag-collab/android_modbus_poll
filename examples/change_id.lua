-- Change a device's slave ID and verify the write by reading it back with the new ID
local ID_REG = 100   -- holding register that stores the slave ID (check the device datasheet, zero-based)
local oldId  = tonumber(input("Current slave ID?", "1"))
local newId  = tonumber(input("New slave ID?", "2"))

mb.connect{ baud = 9600, format = "8N1", timeout = 800, retries = 2 }   -- own connection of the Lua environment

mb.write(oldId, "h", ID_REG, newId)          -- FC06
sleep(500)                                    -- some devices only apply the new ID after a short delay / reboot

local st, v = mb.try(mb.read, newId, "h", ID_REG, 1)
if st == "ok" and v[1] == newId then
  print("OK: new slave ID =", newId)
elseif st == "ok" then
  error("Verification failed: register holds " .. v[1])
else
  error("Verification failed (" .. st .. "): " .. v)
end

mb.disconnect()                               -- optional: the adapter is also released automatically when the script ends
