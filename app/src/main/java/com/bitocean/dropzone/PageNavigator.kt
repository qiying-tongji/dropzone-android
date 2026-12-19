// 页面返回行为由一个状态持有者管理，根页面将返回交给系统。
package com.bitocean.dropzone

internal class PageNavigator {
    var title: String = ""
        private set
    var back: (() -> Unit)? = null
        private set
    fun enter(title: String, back: (() -> Unit)?) { this.title=title; this.back=back }
    fun replaceBack(back: (() -> Unit)?) { this.back=back }
    fun goBack(): Boolean {
        val action=back ?: return false
        action()
        return true
    }
}
