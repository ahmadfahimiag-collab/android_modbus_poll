-- Connection control from Lua (this environment is separate from the Connect/Poll tabs)
for _, d in ipairs(mb.devices()) do print(d.index, d.chip, d.id) end    -- list adapters

mb.connect{ device = 1, baud = 9600, format = "8N1", id = 1 }           -- device: index, "1A86:7523" or part of the name
print(mb.read("h", 0, 1)[1])                                            -- unit omitted -> uses the selected ID (1)

mb.id(5)                                                                 -- select slave ID 5 for calls that omit the unit
print(mb.read("h", 0, 1)[1])
print(mb.read(7, "h", 0, 1)[1])                                         -- ...or give the unit explicitly

-- change the line parameters on the fly, e.g. after the device switched to 19200 8E1
mb.write(5, "h", 200, 19200)                                            -- device-specific "baud" register
sleep(300)
mb.baud(19200)
mb.format("8E1")                                                        -- data bits / parity / stop bits
print(mb.read("h", 0, 1)[1])

local s = mb.settings(); print(s.baud, s.format, s.id)
mb.trace(true)                                                          -- print TX/RX frames in the console
mb.read("h", 0, 1)
mb.disconnect()
print(mb.connected())                                                   --> false
