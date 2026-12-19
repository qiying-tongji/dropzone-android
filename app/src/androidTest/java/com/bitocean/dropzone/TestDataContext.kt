// 每个测试隔离数据库与偏好，夹具不调用真实资料库的清空操作。
package com.bitocean.dropzone

import android.content.Context
import android.content.ContextWrapper
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import java.util.UUID

internal class TestDataContext(context:Context):ContextWrapper(context) {
    private val prefix="regression-${UUID.randomUUID()}-"
    private val preferenceNames=mutableSetOf<String>()
    override fun getApplicationContext():Context=this
    override fun getSharedPreferences(name:String,mode:Int):android.content.SharedPreferences {
        preferenceNames.add(prefix+name)
        return baseContext.getSharedPreferences(prefix+name,mode)
    }
    override fun getDatabasePath(name:String)=baseContext.getDatabasePath(prefix+name)
    override fun deleteDatabase(name:String)=baseContext.deleteDatabase(prefix+name)
    override fun openOrCreateDatabase(name:String,mode:Int,factory:SQLiteDatabase.CursorFactory?) =
        baseContext.openOrCreateDatabase(prefix+name,mode,factory)
    override fun openOrCreateDatabase(name:String,mode:Int,factory:SQLiteDatabase.CursorFactory?,handler:DatabaseErrorHandler?) =
        baseContext.openOrCreateDatabase(prefix+name,mode,factory,handler)
    fun clean() {
        deleteDatabase("memories.db")
        preferenceNames.forEach(baseContext::deleteSharedPreferences)
    }
}
