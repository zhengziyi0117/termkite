package io.github.zhengziyi0117.termkite.data

import org.junit.Assert.*
import org.junit.Test

class OpenSshImportTest {
    @Test fun firstValueDefaultsMultipleAliasesAndNoCredentials() {
        val parsed=OpenSshImport.parse("""
            Host Lab db
                HostName "server.example"
                User operator
                Port=2200
                IdentityFile ~/.ssh/private
            Host lab
                User ignored
            Host * !other
                Port 22
                ServerAliveInterval 60
            Host other
                HostName 2001:db8::7
        """.trimIndent())
        assertEquals(listOf(SshAddressDraft("Lab","server.example","operator",2200),SshAddressDraft("db","server.example","operator",2200),SshAddressDraft("other","2001:db8::7","",22)),parsed.drafts)
        assertEquals(0,parsed.excluded)
        assertFalse(parsed.toString().contains("private"))
    }
    @Test fun neverDropsRoutingOrUnknownPolicySilently() {
        val cfg="""
            Host safe jump-a
                HostName lab.example
            Host jump-*
                ProxyJump bastion
            Host x
                ProxyCommand some-wrapper
            Host remote
                RemoteCommand init
            Host odd
                Port 65536
            Host expanded
                HostName %h.internal
        """.trimIndent()
        val result=OpenSshImport.parse(cfg)
        assertEquals(listOf("safe"),result.drafts.map { it.alias })
        assertEquals(5,result.excluded)
        for(selector in listOf("Include config.d/*","Match exec anything")){
            assertTrue(runCatching { OpenSshImport.parse(cfg+"\n"+selector) }.isFailure)
        }
    }
    @Test fun limitedUtf8DocumentAndAmbiguity() {
        assertTrue(runCatching { OpenSshImport.read("a".repeat(65537).byteInputStream()) }.isFailure)
        assertTrue(runCatching { OpenSshImport.read(byteArrayOf(0xc0.toByte(),0xaf.toByte()).inputStream()) }.isFailure)
        assertTrue(runCatching { OpenSshImport.parse("Host foo\n Include elsewhere") }.isFailure)
        assertEquals(0,OpenSshImport.parse("Host *\n User a").drafts.size)
        assertEquals(1,OpenSshImport.parse("Host literal\n HostName \"unfinished").excluded)
        assertEquals(0,OpenSshImport.parse("Host x\n StrictHostKeyChecking no").drafts.size)
    }
}
