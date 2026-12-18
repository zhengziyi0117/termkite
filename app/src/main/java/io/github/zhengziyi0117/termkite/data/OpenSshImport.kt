package io.github.zhengziyi0117.termkite.data

import java.io.InputStream
import java.net.URI
import java.nio.ByteBuffer
import java.util.Locale

/** An address draft, never SSH account configuration. No passwords, keys, exec, network or expansion. */
internal data class SshAddressDraft(val alias: String, val host: String, val user: String, val port: Int)
internal data class SshImportResult(val drafts: List<SshAddressDraft>, val excluded: Int)

internal object OpenSshImport {
    private const val LIMIT = 64 * 1024
    private val alias = Regex("[A-Za-z0-9][A-Za-z0-9_.-]{0,127}")
    private val selector = Regex("!?[A-Za-z0-9_.*?-]{1,128}")
    private val word = Regex("([A-Za-z][A-Za-z0-9]*)[\\t =]+(.+)")
    private val username = Regex("[A-Za-z0-9_][A-Za-z0-9_.@-]{0,127}")
    private val label = Regex("[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?")
    private val ignored = setOf("identityfile", "identitiesonly", "serveraliveinterval", "serveralivecountmax",
        "tcpkeepalive", "compression", "loglevel", "connecttimeout", "addkeystoagent", "usekeychain")
    private data class Block(val selectors: List<String>, val opts: MutableMap<String,String> = mutableMapOf(), var bad: Boolean = false)

    fun read(input: InputStream): SshImportResult {
        val out = java.io.ByteArrayOutputStream()
        val b = ByteArray(4096)
        while (true) {
            val n = input.read(b)
            if (n < 0) break
            require(n > 0 && out.size()+n <= LIMIT)
            out.write(b,0,n)
        }
        return parse(Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(out.toByteArray())).toString())
    }
    private fun tokens(s: String): List<String> {
        var quote = ' '; val words=mutableListOf<String>(); val token=StringBuilder()
        for(c in s) {
            require(c == '\t' || !c.isISOControl())
            require(c != '\\') // do not reinterpret escapes or line continuations
            if(quote!=' ') {
                if(c==quote) quote=' ' else token.append(c)
            } else when {
                c=='#' && token.isEmpty() -> break
                c=='"' || c=='\'' -> quote=c
                c==' ' || c=='\t' -> if(token.isNotEmpty()){ words += token.toString(); token.clear() }
                else -> token.append(c)
            }
        }
        require(quote==' ')
        if(token.isNotEmpty()) words += token.toString()
        return words
    }
    private fun glob(pattern: String, input: String): Boolean {
        // No regex compiled from import data. Concrete aliases only; glob blocks supply defaults.
        var p=0; var i=0; var star=-1; var checkpoint=0
        while(i<input.length) {
            if(p<pattern.length && (pattern[p]=='?' || pattern[p].equals(input[i],ignoreCase=true))){p++;i++}
            else if(p<pattern.length && pattern[p]=='*'){star=p++;checkpoint=i}
            else if(star>=0){p=star+1;i=++checkpoint}
            else return false
        }
        while(p<pattern.length && pattern[p]=='*') p++
        return p==pattern.length
    }
    private fun matches(block: Block, host: String): Boolean {
        var good = false
        for(p in block.selectors) {
            if(p.startsWith('!')) { if(glob(p.substring(1),host))return false }
            else if(glob(p,host))good=true
        }
        return good
    }
    private fun address(host: String): Boolean {
        if(host.length !in 1..253) return false
        if(':' in host) return host.all { it in "0123456789ABCDEFabcdef:." } &&
            runCatching { URI("ssh://[$host]").host != null }.getOrDefault(false)
        return host.removeSuffix(".").split('.').all(label::matches)
    }
    fun parse(text: String): SshImportResult {
        require(text.length<=LIMIT && '\u0000' !in text)
        val blocks = mutableListOf(Block(listOf("*")))
        val concrete = linkedMapOf<String,String>()
        for(raw in text.lineSequence()) {
            val line=raw.trim()
            if(line.isEmpty() || line.startsWith('#')) continue
            val option=word.matchEntire(line) ?: throw IllegalArgumentException("Unsupported SSH configuration")
            val key=option.groupValues[1].lowercase(Locale.ROOT)
            // Unknown conditional/defaults could apply across every later alias. Never guess.
            require(key !in setOf("include","match"))
            val block=blocks.last()
            when(key) {
                "host" -> {
                    val patterns=tokens(option.groupValues[2]);require(patterns.size in 1..64 && patterns.all(selector::matches))
                    require(blocks.size<=256); blocks += Block(patterns)
                    for(p in patterns.filter(alias::matches)) concrete.putIfAbsent(p.lowercase(Locale.ROOT),p)
                    require(concrete.size<=256)
                }
                "hostname", "user", "port" -> {
                    val v=runCatching { tokens(option.groupValues[2]).single() }.getOrNull()
                    if(v==null)block.bad=true else block.opts.putIfAbsent(key,v)
                }
                in ignored -> Unit // Do not even tokenize or retain paths/credentials.
                else -> block.bad=true // e.g. ProxyJump/ProxyCommand/LocalForward, host-key policy, RemoteCommand
            }
        }
        val drafts=concrete.values.mapNotNull { name ->
            val active=blocks.filter { matches(it,name) }
            if(active.any(Block::bad))return@mapNotNull null
            fun get(k:String)=active.firstNotNullOfOrNull { it.opts[k] }
            val host=get("hostname") ?: name
            val user=get("user").orEmpty()
            val port=get("port")?.let { it.toIntOrNull() ?: 0 } ?: 22
            if(!address(host) || (user.isNotEmpty() && !username.matches(user)) || port !in 1..65535) null
            else SshAddressDraft(name,host,user,port)
        }
        return SshImportResult(drafts,concrete.size-drafts.size)
    }
}
