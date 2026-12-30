package com.edenpractical.anchor

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.InputStreamReader
import java.io.Reader
import java.nio.charset.CodingErrorAction
import java.nio.CharBuffer

/**
 * Private versioned snapshot. Only a caller-owned copy is returned. No filesystem,
 * local-store mutation, reminder scheduling, contacts, permissions or sharing.
 * Call on a worker thread; callers own and clear the passphrase.
 */
internal object PortableSnapshot {
    const val SCHEMA="eden-anchor-backup-v1"

    private fun validate(records:JSONObject) {
        require(records.keys().asSequence().all { it in PortableRecordInventory.portable }) {
            "Unsupported snapshot record"
        }
        PortableRecordInventory.inspect(records)
        PortableNotebookValidation.validate(records)
    }

    /** Capture only explicitly portable data. Unknown store roots fail closed. */
    fun encode(local:JSONObject):ByteArray {
        val inventory=PortableRecordInventory.inspect(local)
        val records=JSONObject()
        inventory.recordKeys.sorted().forEach { key -> records.put(key,local.get(key)) }
        validate(records)
        val raw=JSONObject().put("schema",SCHEMA).put("records",records).toString()
        val buffer=Charsets.UTF_8.newEncoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).encode(CharBuffer.wrap(raw))
        val bytes:ByteArray
        try {
            require(buffer.remaining() in 1..PortableBackup.MAX_PLAINTEXT) { "Snapshot is too large" }
            bytes=ByteArray(buffer.remaining()).also { buffer.get(it) }
        } finally {
            if(buffer.hasArray())buffer.array().fill(0)
        }
        // Verify that the produced snapshot can be read losslessly before encrypting.
        try {
            decode(bytes)
            return bytes
        } catch(e:Exception) {
            bytes.fill(0)
            throw e
        }
    }

    /** Authenticated bytes only when invoked from open(); rejects duplicates before JSONObject construction. */
    fun decode(bytes:ByteArray):JSONObject {
        require(bytes.size in 1..PortableBackup.MAX_PLAINTEXT) { "Invalid snapshot size" }
        val decoder=Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        val root=InputStreamReader(ByteArrayInputStream(bytes),decoder).buffered().use {
            StrictSnapshotJson(it).read() as? JSONObject ?: throw IllegalArgumentException("Invalid snapshot root")
        }
        require(root.length()==2 && root.opt("schema")==SCHEMA && root.has("records")) { "Unrecognized snapshot format" }
        val records=root.opt("records") as? JSONObject ?: throw IllegalArgumentException("Invalid snapshot records")
        validate(records)
        return records
    }

    fun seal(local:JSONObject,passphrase:CharArray):ByteArray {
        val bytes=encode(local)
        try { return PortableBackup.seal(bytes,passphrase) } finally { bytes.fill(0) }
    }

    fun open(archive:ByteArray,passphrase:CharArray):JSONObject {
        val bytes=PortableBackup.open(archive,passphrase)
        try { return decode(bytes) } finally { bytes.fill(0) }
    }
}

/**
 * The Android JSONObject parser is permissive. This deliberately narrow JSON grammar
 * accepts only types used by the portable schema, with exact punctuation, bounded
 * depth/strings/nodes and duplicate-key rejection at every level. No numeric coercion,
 * null, comments, trailing data, non-JSON whitespace or invalid Unicode.
 */
private class StrictSnapshotJson(private val input:Reader) {
    private var next=input.read()
    private var nodes=0
    private val maxDepth=16
    private val maxNodes=1_000_000
    private val maxText=1024*1024
    private fun pull():Int {
        val c=next
        if(c!=-1)next=input.read()
        return c
    }
    private fun ws() {
        while(next==32 || next==9 || next==10 || next==13)pull()
    }
    private fun expect(c:Char) {
        require(pull()==c.code) { "Invalid JSON punctuation" }
    }
    private fun literal(word:String) {
        word.forEach { expect(it) }
    }
    fun read():Any {
        val v=value(0)
        ws()
        require(next==-1) { "Unexpected trailing data" }
        return v
    }
    private fun value(depth:Int):Any {
        require(depth<=maxDepth && ++nodes<=maxNodes) { "Snapshot structure too large" }
        ws()
        return when(next) {
            '{'.code -> obj(depth)
            '['.code -> array(depth)
            '"'.code -> string(maxText)
            't'.code -> { literal("true");true }
            'f'.code -> { literal("false");false }
            '-'.code,in '0'.code..'9'.code -> integer()
            else -> throw IllegalArgumentException("Unsupported JSON value")
        }
    }
    private fun obj(depth:Int):JSONObject {
        expect('{');ws()
        val o=JSONObject()
        if(next=='}'.code) { pull();return o }
        while(true) {
            require(next=='"'.code) { "Expected object name" }
            val name=string(512)
            require(!o.has(name)) { "Duplicate object name" }
            ws();expect(':')
            o.put(name,value(depth+1))
            ws()
            if(next=='}'.code) { pull();return o }
            expect(',');ws()
        }
    }
    private fun array(depth:Int):JSONArray {
        expect('[');ws()
        val a=JSONArray()
        if(next==']'.code) { pull();return a }
        while(true) {
            a.put(value(depth+1))
            ws()
            if(next==']'.code) { pull();return a }
            expect(',');ws()
        }
    }
    private fun integer():Int {
        val b=StringBuilder()
        if(next=='-'.code)b.append(pull().toChar())
        require(next in '0'.code..'9'.code) { "Invalid integer" }
        if(next=='0'.code) {
            b.append(pull().toChar())
            require(next !in '0'.code..'9'.code) { "Invalid integer" }
        } else {
            while(next in '0'.code..'9'.code) {
                require(b.length<11) { "Integer out of range" }
                b.append(pull().toChar())
            }
        }
        return b.toString().toIntOrNull() ?: throw IllegalArgumentException("Integer out of range")
    }
    private fun string(limit:Int):String {
        expect('"')
        val b=StringBuilder()
        while(next!='"'.code) {
            val c=pull()
            require(c>=32) { "Incomplete or invalid JSON text" }
            if(c=='\\'.code) {
                val esc=pull()
                when(esc) {
                    '"'.code,'\\'.code,'/'.code -> b.append(esc.toChar())
                    'b'.code -> b.append('\b')
                    'f'.code -> b.append('\u000c')
                    'n'.code -> b.append('\n')
                    'r'.code -> b.append('\r')
                    't'.code -> b.append('\t')
                    'u'.code -> {
                        var n=0
                        repeat(4) {
                            val x=pull()
                            val digit=when(x) {
                                in '0'.code..'9'.code -> x-'0'.code
                                in 'a'.code..'f'.code -> x-'a'.code+10
                                in 'A'.code..'F'.code -> x-'A'.code+10
                                else -> -1
                            }
                            require(digit>=0) { "Invalid Unicode escape" }
                            n=(n shl 4)+digit
                        }
                        b.append(n.toChar())
                    }
                    else -> throw IllegalArgumentException("Invalid JSON escape")
                }
            } else b.append(c.toChar())
            require(b.length<=limit) { "Snapshot text too large" }
        }
        expect('"')
        var i=0
        while(i<b.length) {
            val c=b[i++]
            if(Character.isHighSurrogate(c)) {
                require(i<b.length && Character.isLowSurrogate(b[i])) { "Invalid Unicode text" }
                i++
            } else require(!Character.isLowSurrogate(c)) { "Invalid Unicode text" }
        }
        return b.toString()
    }
}
