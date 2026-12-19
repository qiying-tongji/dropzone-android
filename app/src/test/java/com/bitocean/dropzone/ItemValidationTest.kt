// 非法草稿必须在任何 SQL 之前失败。
package com.bitocean.dropzone

import org.junit.Test

class ItemValidationTest {
    @Test fun photoMayHaveUnknownTakenDate() { ItemValidation.check(ItemDraft(kind="photo",title="照片")) }
    @Test fun validEventMaySpanDates() {
        ItemValidation.check(ItemDraft(kind="event",title="事件",date="2026-01-01",end="2026-01-02"))
    }
    @Test(expected=IllegalArgumentException::class) fun blankTitleFails() {
        ItemValidation.check(ItemDraft(date="2026-01-01"))
    }
    @Test(expected=IllegalArgumentException::class) fun impossibleDateFails() {
        ItemValidation.check(ItemDraft(title="文字",date="2026-02-30"))
    }
    @Test(expected=IllegalArgumentException::class) fun reversedEventFails() {
        ItemValidation.check(ItemDraft(kind="event",title="事件",date="2026-01-02",end="2026-01-01"))
    }
    @Test(expected=IllegalArgumentException::class) fun unsupportedUrlFails() {
        ItemValidation.check(ItemDraft(kind="link",title="链接",date="2026-01-01",uri="file:///private"))
    }
    @Test(expected=IllegalArgumentException::class) fun embeddedUrlCredentialsFail() {
        ItemValidation.check(ItemDraft(kind="link",title="链接",date="2026-01-01",uri="https://user:pass@example.com"))
    }
}
