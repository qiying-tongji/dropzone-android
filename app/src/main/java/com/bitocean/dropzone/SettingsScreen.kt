// 管理相册、识别与本地数据选项。
package com.bitocean.dropzone

import android.app.*
import android.content.*
import android.graphics.*
import android.os.*
import android.view.*
import android.widget.*

internal fun MainActivity.settings(){tab="设置"
  frame("设置与隐私"); pageRefresh={settings()}
  txt(content,getString(R.string.settings_screen_text_001),13,false,muted)
  val aiStatus=when {
      localAi.enabled && !localAi.runtime.present(com.bitocean.dropzone.ai.ModelKind.Embedding) -> "已关闭（缺少向量模型）"
      localAi.enabled && localAi.descriptions -> "已开启（含图片描述）"
      localAi.enabled -> "已开启（仅向量检索）"
      else -> "已关闭"
  }
  settingRow(getString(R.string.ai_settings_title),"${getString(R.string.ai_settings_summary)} · $aiStatus") {
      startActivity(Intent(this,com.bitocean.dropzone.ai.LocalModelsActivity::class.java))
  }
  settingRow("最近删除","${uiData.trashCount} 项 · 保留 30 天"){trashPage()}
  section(getString(R.string.settings_screen_text_002))
  settingRow(getString(R.string.settings_screen_text_003),getString(R.string.settings_screen_text_004)){pick()}
  settingRow(getString(R.string.settings_screen_text_005),if(photos.albumActive())getString(R.string.settings_screen_text_006) else if(photos.partialPermission())getString(R.string.settings_screen_text_007) else getString(R.string.settings_screen_text_008)){enableAlbum()}
  if(prefs.getBoolean("album",false)){settingRow(getString(R.string.settings_screen_text_009),albumProgress.ifBlank{getString(R.string.settings_screen_text_010)}){scan(true)}
  settingRow(getString(R.string.settings_screen_text_011),getString(R.string.settings_screen_text_012)){disableAlbum()}}
  section(getString(R.string.settings_screen_text_013))
  settingRow(getString(R.string.settings_screen_text_014),if(prefs.getBoolean("ocr",false))getString(R.string.settings_screen_text_015) else getString(R.string.settings_screen_text_008)){if(prefs.getBoolean("ocr",false))disableOcr()else consentOcr{visibleItems().filter{it.kind=="photo"&&(it.ocr.isBlank()||it.labels.isBlank())}.forEach{ocr(it.id)}
  settings()}}
  settingRow(getString(R.string.settings_screen_text_016),getString(R.string.settings_screen_text_017)){clearOcr()}
  settingRow(getString(R.string.settings_screen_text_018),if(prefs.getBoolean("review",true))getString(R.string.settings_screen_text_015) else getString(R.string.settings_screen_text_019)){prefs.edit().putBoolean("review",!prefs.getBoolean("review",true)).apply()
  settings()}
  section(getString(R.string.settings_screen_text_020))
  settingRow(getString(R.string.settings_screen_text_021),getString(R.string.settings_screen_text_022)){performData({db.writableDatabase.execSQL("DELETE FROM excluded")}) {
  if(photos.albumActive())scan(true)
  toast(getString(R.string.settings_screen_text_023))}}
  txt(content,getString(R.string.settings_screen_text_024),14,true,red).apply{setPadding(dp(12),dp(16),dp(12),dp(16))
  background=shape(getColor(R.color.danger_surface),12)
  setOnClickListener{confirmClear()}}}
// 统一设置项的说明和操作入口。
internal fun MainActivity.settingRow(title:String,sub:String,click:()->Unit){val r=row(content).apply{setPadding(dp(4),dp(9),dp(4),dp(9))
  setOnClickListener{click()}}
  val info=col(r).apply{layoutParams=LinearLayout.LayoutParams(0,-2,1f)}
  txt(info,title,14,false)
  gap(info,5)
  txt(info,sub,12,false,muted)
  txt(r,"›",26,false,muted)
  content.addView(View(this).apply{setBackgroundColor(line)},LinearLayout.LayoutParams(-1,dp(1)))}
