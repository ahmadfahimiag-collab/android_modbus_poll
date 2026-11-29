package com.example.modbuspoll

import java.nio.ByteBuffer

/** Data types (like Modbus Poll display formats). `regs` = registers per value. */
enum class DType(val regs: Int) {
    U16(1), S16(1), HEX(1), BIN(1), U32(2), S32(2), F32(2), U64(4), S64(4), F64(4), STR(0);
    companion object {
        fun parse(s: String?): DType = when ((s ?: "u16").lowercase()) {
            "u16", "uint16", "unsigned" -> U16
            "s16", "i16", "int16", "signed" -> S16
            "hex" -> HEX
            "bin", "binary" -> BIN
            "u32", "uint32", "ulong" -> U32
            "s32", "i32", "int32", "long" -> S32
            "f32", "float", "float32" -> F32
            "u64", "uint64" -> U64
            "s64", "i64", "int64" -> S64
            "f64", "double", "float64" -> F64
            "str", "string", "ascii" -> STR
            else -> throw IllegalArgumentException("unknown type '$s'")
        }
    }
}

/**
 * Byte/word order for multi-register values (for a 32-bit value 0xAABBCCDD):
 * ABCD = big-endian (regs AABB, CCDD)  CDAB = word-swapped (CCDD, AABB)
 * BADC = byte-swapped (BBAA, DDCC)     DCBA = little-endian (DDCC, BBAA)
 */
enum class Order {
    ABCD, CDAB, BADC, DCBA;
    companion object {
        fun parse(s: String?): Order = if (s == null) ABCD else try { valueOf(s.uppercase()) }
        catch (e: IllegalArgumentException) { throw IllegalArgumentException("unknown byte order '$s' (ABCD, CDAB, BADC, DCBA)") }
    }
}

object Codec {
    private fun swapped(o: Order) = o == Order.BADC || o == Order.DCBA
    private fun wordRev(o: Order) = o == Order.CDAB || o == Order.DCBA

    /** registers → big-endian byte array of the logical value */
    fun toBytes(w: List<Int>, o: Order): ByteArray {
        val words = if (wordRev(o)) w.reversed() else w
        val out = ByteArray(words.size * 2)
        words.forEachIndexed { i, x ->
            val hi = (x shr 8) and 0xFF; val lo = x and 0xFF
            out[2 * i] = (if (swapped(o)) lo else hi).toByte()
            out[2 * i + 1] = (if (swapped(o)) hi else lo).toByte()
        }
        return out
    }

    fun fromBytes(b: ByteArray, o: Order): List<Int> {
        val words = List(b.size / 2) { i ->
            val x = b[2 * i].toInt() and 0xFF; val y = b[2 * i + 1].toInt() and 0xFF
            if (swapped(o)) (y shl 8) or x else (x shl 8) or y
        }
        return if (wordRev(o)) words.reversed() else words
    }

    /** Values: Long (ints), Double (floats, u64), String (hex/bin/str). STR returns one string. */
    fun decode(regs: List<Int>, t: DType, o: Order = Order.ABCD): List<Any> {
        if (t == DType.STR) return listOf(String(toBytes(regs, o), Charsets.ISO_8859_1).trimEnd('\u0000'))
        val n = t.regs
        return (0 until regs.size / n).map { i ->
            val bb = ByteBuffer.wrap(toBytes(regs.subList(i * n, (i + 1) * n), o))
            when (t) {
                DType.U16 -> (bb.short.toInt() and 0xFFFF).toLong()
                DType.S16 -> bb.short.toLong()
                DType.HEX -> "%04X".format(bb.short.toInt() and 0xFFFF)
                DType.BIN -> Integer.toBinaryString(bb.short.toInt() and 0xFFFF).padStart(16, '0')
                DType.U32 -> bb.int.toLong() and 0xFFFFFFFFL
                DType.S32 -> bb.int.toLong()
                DType.F32 -> bb.float.toString().toDouble()
                DType.U64 -> bb.long.toULong().toDouble()   // exact up to 2^53
                DType.S64 -> bb.long
                DType.F64 -> bb.double
                DType.STR -> ""
            }
        }
    }

    private fun toL(v: Any): Long = when (v) {
        is Long -> v
        is Number -> v.toDouble().toLong()
        else -> v.toString().trim().let { if (it.startsWith("0x", true)) it.drop(2).toLong(16) else it.toLongOrNull() ?: it.toDouble().toLong() }
    }
    private fun toD(v: Any): Double = if (v is Number) v.toDouble() else v.toString().trim().toDouble()

    fun encode(values: List<Any>, t: DType, o: Order = Order.ABCD): List<Int> {
        if (t == DType.STR) {
            var b = values.joinToString("") { it.toString() }.toByteArray(Charsets.ISO_8859_1)
            if (b.size % 2 != 0) b += 0.toByte()
            return fromBytes(b, o)
        }
        val out = ArrayList<Int>()
        for (v in values) {
            val bb = ByteBuffer.allocate(t.regs * 2)
            when (t) {
                DType.U16, DType.S16 -> bb.putShort(toL(v).toShort())
                DType.HEX -> bb.putShort((if (v is String) v.trim().removePrefix("0x").toInt(16) else toL(v).toInt()).toShort())
                DType.BIN -> bb.putShort((if (v is String) v.trim().removePrefix("0b").toInt(2) else toL(v).toInt()).toShort())
                DType.U32, DType.S32 -> bb.putInt(toL(v).toInt())
                DType.F32 -> bb.putFloat(toD(v).toFloat())
                DType.U64, DType.S64 -> bb.putLong(toL(v))
                DType.F64 -> bb.putDouble(toD(v))
                DType.STR -> {}
            }
            out += fromBytes(bb.array(), o)
        }
        return out
    }

    fun format(regs: List<Int>, t: DType, o: Order = Order.ABCD): List<String> = decode(regs, t, o).map { it.toString() }
}
