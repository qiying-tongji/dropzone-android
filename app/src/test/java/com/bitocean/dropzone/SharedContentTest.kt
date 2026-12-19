// 分享解析无需 Android 环境；保留正文并仅把合法公开链接作为链接资料。
package com.bitocean.dropzone

import org.junit.Assert.*
import org.junit.Test

class SharedContentTest {
    @Test fun plainTextRetainsBodyAndUsesTitleLimit() {
        val text="记忆".repeat(40)
        val entry=SharedContent.parse(text,null)
        assertEquals(text,entry.body)
        assertEquals(text.take(50),entry.title)
        assertNull(entry.url)
        assertEquals("",entry.titleSource)
    }
    @Test fun linkUsesHostWhenNoSubjectIsProvided() {
        val entry=SharedContent.parse("收藏 https://example.com/travel",null)
        assertEquals("example.com",entry.title)
        assertEquals("https://example.com/travel",entry.url)
        assertEquals("网址域名",entry.titleSource)
    }
    @Test fun suppliedSubjectIsKept() {
        val entry=SharedContent.parse("https://example.com","攻略")
        assertEquals("攻略",entry.title)
        assertEquals("分享时提供",entry.titleSource)
    }
    @Test fun blankSubjectFallsBackToHost() {
        assertEquals("example.com",SharedContent.parse("https://example.com"," ").title)
    }
    @Test fun credentialBearingLinkRemainsText() {
        val text="https://name:password@example.com"
        val entry=SharedContent.parse(text,null)
        assertNull(entry.url)
        assertEquals(text,entry.body)
    }
    @Test(expected=IllegalArgumentException::class) fun emptyShareIsRejected() {
        SharedContent.parse(" ",null)
    }
}
