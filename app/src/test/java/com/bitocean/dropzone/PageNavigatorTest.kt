// 根页交回系统，二级页只调用当前返回操作。
package com.bitocean.dropzone

import org.junit.Assert.*
import org.junit.Test

class PageNavigatorTest {
    @Test fun rootHasNoApplicationBackAction() {
        val navigator=PageNavigator()
        navigator.enter("合集",null)
        assertFalse(navigator.goBack())
    }
    @Test fun replacementDoesNotCallOldPage() {
        val navigator=PageNavigator()
        var old=0
        var current=0
        navigator.enter("旧页") { old++ }
        navigator.enter("新页") { current++ }
        assertTrue(navigator.goBack())
        assertEquals(0,old)
        assertEquals(1,current)
    }
    @Test fun returningCanEnterParentPage() {
        val navigator=PageNavigator()
        navigator.enter("详情") { navigator.enter("合集",null) }
        navigator.goBack()
        assertEquals("合集",navigator.title)
        assertFalse(navigator.goBack())
    }
}
