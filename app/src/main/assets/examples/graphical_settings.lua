-- Settings come from the app: choose adapter / baud / format / ID in the Script tab's "Connection" panel
-- (tap the status line), then run this script. mb.connect() with no arguments uses those settings.
mb.connect()
print(mb.settings().baud, mb.settings().format, mb.id())

-- Your own settings window
local cfg = ui.form("Test parameters", {
  { key = "start", label = "Start address", type = "number", default = 0 },
  { key = "count", label = "Quantity",      type = "number", default = 2 },
  { key = "order", label = "Float byte order", type = "choice", options = { "ABCD", "CDAB", "BADC", "DCBA" }, default = "ABCD" },
  { key = "raw",   label = "Print raw registers", type = "bool", default = false },
  { key = "note",  label = "Comment", type = "text", default = "" },
})
if not cfg then print("cancelled"); return end

local v = mb.read("h", cfg.start, cfg.count, "f32", cfg.order)
for i, x in ipairs(v) do print(i, x) end
if cfg.raw then print(table.concat(mb.read("h", cfg.start, cfg.count * 2), " ")) end

-- Messages and confirmation windows
ui.message("Reading finished")
if ui.confirm("Write test value 1 to register 10?") then mb.write("h", 10, 1) end
