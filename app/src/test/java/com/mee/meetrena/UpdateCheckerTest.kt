package com.mee.meetrena

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {

    @Test
    fun `versão com sufixo de teste é comparada pelo número`() {
        assertEquals(listOf(0, 2, 0), UpdateChecker.numericParts("0.2.0-teste"))
        assertEquals(listOf(0, 2, 1), UpdateChecker.numericParts("v0.2.1"))
    }

    @Test
    fun `nova versão é detectada`() {
        assertTrue(UpdateChecker.isNewer("0.2.1", "0.2.0"))
        assertTrue(UpdateChecker.isNewer("0.3.0", "0.2.9"))
        assertTrue(UpdateChecker.isNewer("1.0.0", "0.9.9"))
    }

    @Test
    fun `mesma versão ou anterior não é atualização`() {
        assertFalse(UpdateChecker.isNewer("0.2.0", "0.2.0"))
        assertFalse(UpdateChecker.isNewer("0.2.0-teste", "0.2.0"))
        assertFalse(UpdateChecker.isNewer("0.1.9", "0.2.0"))
    }

    @Test
    fun `parse escolhe a primeira release com APK e ignora rascunho`() {
        val json = """
            [
              {"tag_name":"v0.3.0","draft":true,"assets":[{"name":"meetrena.apk","browser_download_url":"https://x/a.apk","size":10}]},
              {"tag_name":"v0.2.0-teste","draft":false,"assets":[
                 {"name":"notas.txt","browser_download_url":"https://x/n.txt","size":1},
                 {"name":"meeTrena-0.2.0-teste.apk","browser_download_url":"https://x/m.apk","size":20498848}]}
            ]
        """.trimIndent()
        val r = UpdateChecker.parseLatest(json)!!
        assertEquals("v0.2.0-teste", r.tag)
        assertEquals("0.2.0-teste", r.version)
        assertEquals("meeTrena-0.2.0-teste.apk", r.apkName)
        assertEquals("https://x/m.apk", r.apkUrl)
        assertEquals(20498848L, r.apkSize)
    }

    @Test
    fun `sem nenhuma APK retorna nulo`() {
        val json = """[{"tag_name":"v0.1.0","draft":false,"assets":[{"name":"leia.md","browser_download_url":"u","size":1}]}]"""
        assertNull(UpdateChecker.parseLatest(json))
        assertNull(UpdateChecker.parseLatest("[]"))
    }
}
