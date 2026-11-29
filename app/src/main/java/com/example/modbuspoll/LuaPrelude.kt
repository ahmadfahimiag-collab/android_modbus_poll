package com.example.modbuspoll

/** Lua helpers (fmt, bits, enum) loaded before every user script. Tested on Lua 5.2 (same dialect as LuaJ). */
val LUA_PRELUDE = """-- ===== built-in helpers: fmt (number formatting), bits (mask/shift/fields), enum (number <-> text) =====
fmt = {}
local DIG = "0123456789ABCDEF"
local function tobase(v, base)
  if v == 0 then return "0" end
  local t = {}
  while v > 0 do
    local d = v % base
    t[#t + 1] = DIG:sub(d + 1, d + 1)
    v = (v - d) / base
  end
  return string.reverse(table.concat(t))
end
local function norm(v, nbits)           -- integer; negatives become two's complement of nbits
  v = tonumber(v)
  assert(v, "fmt: number expected")
  v = math.floor(v)
  if v < 0 then v = v + 2 ^ nbits end
  return v
end
local function pad(s, n)
  if #s < n then return string.rep("0", n - #s) .. s end
  return s
end

function fmt.hex(v, width, prefix)      -- fmt.hex(2597) -> "0x0A25"   width = number of hex digits (default 4)
  width = width or 4
  if prefix == nil then prefix = "0x" end
  return prefix .. pad(tobase(norm(v, width * 4), 16), width)
end

function fmt.bin(v, width, group)       -- fmt.bin(5, 8, true) -> "0000 0101"   width = bits (default 16)
  width = width or 16
  local s = pad(tobase(norm(v, width), 2), width)
  if group then
    local g = (type(group) == "number") and group or 4
    s = s:reverse():gsub(string.rep(".", g), "%0 "):reverse():gsub("^ ", "")
  end
  return s
end

function fmt.dec(v, digits)             -- fmt.dec(-5) -> "-5"   fmt.dec(7, 4) -> "0007"
  v = math.floor(assert(tonumber(v), "fmt: number expected"))
  local neg = v < 0
  local s = string.format("%.0f", neg and -v or v)
  if digits then s = pad(s, digits) end
  return (neg and "-" or "") .. s
end

function fmt.signed(v, nbits)           -- reinterpret unsigned as signed: fmt.signed(65535, 16) -> -1
  nbits = nbits or 16
  v = math.floor(assert(tonumber(v), "fmt: number expected"))
  if v >= 2 ^ (nbits - 1) then v = v - 2 ^ nbits end
  return math.floor(v)
end

function fmt.parse(s)                   -- "0x1F" / "0b1010" / "31" / "0001 0010" (with 0b) -> number, nil if invalid
  if type(s) == "number" then return s end
  s = tostring(s):gsub("[%s_]", "")
  local h = s:match("^0[xX](%x+)${'$'}")
  if h then return tonumber(h, 16) end
  local b = s:match("^0[bB]([01]+)${'$'}")
  if b then return tonumber(b, 2) end
  return tonumber(s)
end

bits = {}
local function mask(width) return 2 ^ width - 1 end

function bits.get(v, pos, width)        -- (v >> pos) & mask(width)
  return bit32.band(bit32.rshift(v, pos), mask(width or 1))
end
function bits.test(v, pos) return bits.get(v, pos, 1) == 1 end
function bits.set(v, pos, width, val)   -- replace `width` bits at `pos` with val
  local m = mask(width)
  return bit32.bor(bit32.band(v, bit32.bnot(bit32.lshift(m, pos))), bit32.lshift(bit32.band(val, m), pos))
end
function bits.on(v, pos) return bits.set(v, pos, 1, 1) end
function bits.off(v, pos) return bits.set(v, pos, 1, 0) end
function bits.toggle(v, pos) return bit32.bxor(v, bit32.lshift(1, pos)) end
function bits.shl(v, n) return bit32.lshift(v, n) end
function bits.shr(v, n) return bit32.rshift(v, n) end
function bits.u32(hi, lo) return hi * 65536 + lo end                       -- two 16-bit registers -> 32-bit
function bits.split32(v) return math.floor(v / 65536) % 65536, v % 65536 end  -- 32-bit -> hi, lo

function bits.names(v, map, sep)        -- map = {[0]="Ready",[3]="Alarm"} -> names of the bits that are set
  local keys = {}
  for pos in pairs(map) do keys[#keys + 1] = pos end
  table.sort(keys)
  local out = {}
  for _, pos in ipairs(keys) do
    if bits.test(v, pos) then out[#out + 1] = map[pos] end
  end
  if sep then return table.concat(out, sep) end
  return out
end

function bits.unpack(v, spec)           -- spec = {{"mode",0,2},{"enable",2,1}} -> {mode=..., enable=...}
  local r = {}
  for _, f in ipairs(spec) do r[f[1]] = bits.get(v, f[2], f[3] or 1) end
  return r
end
function bits.pack(spec, t, v)          -- inverse of unpack; starts from v (default 0), only fields present in t change
  v = v or 0
  for _, f in ipairs(spec) do
    if t[f[1]] ~= nil then v = bits.set(v, f[2], f[3] or 1, t[f[1]]) end
  end
  return v
end

enum = {}
function enum.new(map, default)         -- {[0]="Off",[1]="On"}  or  {Off=0, On=1}
  local e = { names = {}, values = {} }
  for k, v in pairs(map) do
    if type(k) == "number" then
      e.names[k] = v; e.values[string.lower(v)] = k
    else
      e.names[v] = k; e.values[string.lower(k)] = v
    end
  end
  function e.name(self, n, fallback)    -- number -> text
    local s = self.names[n]
    if s ~= nil then return s end
    if fallback ~= nil then return fallback end
    if default ~= nil then return default end
    return "unknown(" .. tostring(n) .. ")"
  end
  function e.value(self, s)             -- text -> number (case-insensitive), nil if unknown
    return self.values[string.lower(tostring(s))]
  end
  function e.list(self)                 -- sorted array of {value=, name=}
    local keys = {}
    for k in pairs(self.names) do keys[#keys + 1] = k end
    table.sort(keys)
    local out = {}
    for _, k in ipairs(keys) do out[#out + 1] = { value = k, name = self.names[k] } end
    return out
  end
  return e
end
"""
