// 应用入口：管理页面共享状态、生命周期和系统回调，页面布局由各页面文件负责。
package com.bitocean.dropzone

import android.app.*
import android.content.*
import android.graphics.*
import android.os.*
import android.provider.MediaStore
import android.database.ContentObserver
import android.view.*
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.core.view.WindowCompat
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import java.time.LocalDate
import java.util.concurrent.Executors

class MainActivity : ComponentActivity() {
 internal lateinit var db: Store
 internal lateinit var photos:PhotoLibrary
 internal val visualSearch by lazy{VisualSearch(this,db,photos)}
 internal var albumScanning=false
 internal var rescanRequested=false
 internal var albumProgress=""
 internal var importProgress=""
 internal var screen=""
 internal var refreshReviewPage:(()->Unit)?=null
 internal var homeDate=LocalDate.now()
 internal var shownPhoto:Long?=null
 internal var searchFilter="全部"
 internal var dateFilter:ClosedRange<LocalDate>?=null
 internal var ignoreParsedDate=false
 internal var tagFilter=""
 internal val photoPicker=registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()){uris->
  if(uris.isNotEmpty()) importPhotos(uris,false)
 }
 private val mediaHandler=Handler(Looper.getMainLooper())
 private val recheckMedia=Runnable{if(alive&&::photos.isInitialized)reconcile()}
 private val albumObserver=object:ContentObserver(mediaHandler){
  override fun onChange(selfChange:Boolean){
   mediaHandler.removeCallbacks(recheckMedia)
   mediaHandler.postDelayed(recheckMedia,400)
  }
 }
 internal val prefs by lazy { getSharedPreferences("settings",0) }
 internal val worker=Executors.newSingleThreadExecutor()
 internal val navy=Color.rgb(35,34,31); internal val blue=Color.rgb(113,87,49)
 internal val muted=Color.rgb(111,107,99); internal val line=Color.rgb(231,227,218)
 internal val surface=Color.rgb(251,250,247); internal val pale=Color.rgb(241,238,231)
 internal val green=Color.rgb(31,153,108); internal val red=Color.rgb(205,75,82)
 internal lateinit var root:LinearLayout; internal lateinit var content:LinearLayout
 internal var tab="合集"; internal var query=""; internal var filter="全部"; internal var exportId=0L; internal var alive=true
 // 只有二级页面接管返回；主页交回系统处理退出手势。
 private val pageBack = object : OnBackPressedCallback(false) {
     override fun handleOnBackPressed() {
         currentBack?.invoke()
     }
 }
 internal var currentBack: (() -> Unit)? = null
     set(value) {
         field = value
         pageBack.isEnabled = value != null
     }
 internal val myCollectionNames = listOf("旅行","购物","学习","工作","重要")
 internal val offlinePlaces by lazy { OfflinePlaceNames(assets) }
 internal val smartCollectionNames=setOf("人物","风景","建筑","动物","美食","文字图片")

 override fun onCreate(savedInstanceState: Bundle?) {
     super.onCreate(savedInstanceState)
     onBackPressedDispatcher.addCallback(this, pageBack)
     db = Store(this)
     photos = PhotoLibrary(this, db)
     db.localizeLabels()
     WindowCompat.setDecorFitsSystemWindows(window, false)
     WindowCompat.getInsetsController(window, window.decorView).apply {
         isAppearanceLightStatusBars = true
         isAppearanceLightNavigationBars = true
     }
     home()
     receive(intent)
 }
 override fun onNewIntent(i:Intent){super.onNewIntent(i);receive(i)}
 // 页面可见时监听媒体库变化，与停止时注销配对。
 override fun onStart(){
  super.onStart()
  runCatching{contentResolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,true,albumObserver)}
 }
 override fun onStop(){mediaHandler.removeCallbacks(recheckMedia);contentResolver.unregisterContentObserver(albumObserver);super.onStop()}
 override fun onResume(){
  super.onResume()
  if(::db.isInitialized){
   if(PhotoGroupingWorker.optedIn(this,PhotoGroupingWorker.PLACE)&&!PhotoGroupingWorker.hasLocation(this))
    PhotoGroupingWorker.setEnabled(this,extras,PhotoGroupingWorker.PLACE,false)
   reconcile()
   schedulePhotoGrouping()
  }
 }
 override fun onDestroy(){alive=false;worker.shutdownNow();super.onDestroy()}

 internal fun visibleItems():List<Memory>{
  val grants=photos.manualGrants()
  return db.all().filter{photos.accessible(it,grants,includeUnavailable=true)}
 }
 // 文件选择器返回后再次检查访问权，避免导出已撤销授权的内容。
 internal val exportDocument = registerForActivityResult(
     ActivityResultContracts.CreateDocument("text/plain")
 ) { destination ->
     if (destination == null) return@registerForActivityResult
     val event = db.get(exportId) ?: return@registerForActivityResult toast("事件已不可用")
     runCatching {
         val entries = (db.members(event.id) + db.journalsFor(event.id)).distinctBy { it.id }
         checkNotNull(contentResolver.openOutputStream(destination)).bufferedWriter().use { writer ->
             writer.appendLine(event.title).appendLine(event.dateLabel).appendLine(event.body)
             entries.filter { photos.accessible(it) }.forEach { item ->
                 writer.appendLine().appendLine(item.title).appendLine(item.body)
                 writer.appendLine(if (item.kind == "link") item.uri else "")
             }
         }
     }.onSuccess { toast("已导出事件") }.onFailure { toast("导出失败") }
 }

 // 部分授权不能开启全库索引，仍允许通过选择器导入。
 internal val albumPermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
  if(photos.fullPermission())startAlbum()
  else {
   toast(if(photos.partialPermission())"仅部分照片可访问，仍需手动选择要加入的照片" else "未获得全量权限，仍可手动添加照片")
   if(screen=="设置与隐私")settings()
  }
 }
 internal val extras by lazy { MemoryExtras(db) }
 internal val locationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
  if (granted) PhotoGroupingWorker.setEnabled(this, extras, PhotoGroupingWorker.PLACE, true)
  else toast("未授权读取照片位置，仍可手动指定地点")
  if (screen == "地点") groupedPhotos(PhotoGroupingWorker.PLACE)
 }
 internal val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
  if (!granted) toast("提醒已保存，可在应用内查看到期事项")
 }
 internal var groupWork: androidx.lifecycle.LiveData<List<androidx.work.WorkInfo>>? = null

 internal fun accessibleMemories(): List<Memory> = visibleItems().filter { photos.accessible(it) }

 internal fun askName(title: String, initial: String = "", save: (String) -> Unit) {
  val input = EditText(this).apply { setSingleLine(); setText(initial); setSelectAllOnFocus(true) }
  val dialog = AlertDialog.Builder(this).setTitle(title).setView(input).setNegativeButton("取消", null)
   .setPositiveButton("保存", null).show()
  dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
   val name = input.text.toString().trim()
   if (name.isBlank()) input.error = "请输入名称"
   else { dialog.dismiss(); save(name) }
  }
 }

}
