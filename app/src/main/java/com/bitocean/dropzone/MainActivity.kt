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
import androidx.lifecycle.AbstractSavedStateViewModelFactory
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.core.view.WindowCompat
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import java.time.LocalDate
import java.util.concurrent.Executors

@OptIn(kotlinx.coroutines.FlowPreview::class)
class MainActivity : ComponentActivity() {
 internal lateinit var db: Store
 internal lateinit var photos:PhotoLibrary
 internal val appContainer get() = (application as DropZoneApplication).container
 internal val visualSearch get() = appContainer.visual
 internal val localAi get() = appContainer.ai
 internal val dataReader get() = appContainer.readModels
 internal val importRepository get() = appContainer.imports
 internal val reminderRepository get() = appContainer.reminders
 internal val photoGroupRepository get() = appContainer.groups
 internal val searchModel by lazy { screenModel(SearchViewModel::class.java) }
 internal val agentModel by lazy { screenModel(com.bitocean.dropzone.ai.AgentConversationViewModel::class.java) }
 internal var chatWasReady=false
 internal var agentRenderer: ((com.bitocean.dropzone.ai.AgentConversationState) -> Unit)? = null
 internal val detailModel by lazy { screenModel(DetailViewModel::class.java) }
 internal val editorModel by lazy { screenModel(EditorViewModel::class.java) }
 private fun <T : ViewModel> screenModel(type: Class<T>): T {
     val factory = object : AbstractSavedStateViewModelFactory(this@MainActivity, null) {
         override fun <V : ViewModel> create(key: String, modelClass: Class<V>, handle: SavedStateHandle): V {
             val model = when (modelClass) {
                 SearchViewModel::class.java -> SearchViewModel(handle, appContainer.traditionalSearchService,
                    changes = DataChanges.changes)
                 com.bitocean.dropzone.ai.AgentConversationViewModel::class.java ->
                    com.bitocean.dropzone.ai.AgentConversationViewModel(handle, appContainer.conversations,
                        changes = merge(DataChanges.changes, appContainer.ai.changes),shared=appContainer.conversationTask)
                 DetailViewModel::class.java -> DetailViewModel(handle, appContainer.items, changes = merge(DataChanges.changes,appContainer.ai.changes))
                 EditorViewModel::class.java -> EditorViewModel(handle, appContainer.items)
                 else -> error(getString(R.string.main_activity_text_001))
             }
             @Suppress("UNCHECKED_CAST")
             return model as V
         }
     }
     return ViewModelProvider(this, factory)[type]
 }
 internal var uiData = UiDataSnapshot()
 internal val uiExtras get() = uiData.extras
 internal var detailRenderer: ((DetailUiState) -> Unit)? = null
 internal var editorRenderer: ((EditorUiState) -> Unit)? = null
 internal var editorDialog: Dialog? = null
 internal var pageRefresh: (() -> Unit)? = null
 private var dataReady = false
 private var pendingReceive: Intent? = null
 private var intentHandled = false
 internal var searchRenderer: ((SearchUiState) -> Unit)? = null
 internal var albumScanning=false
 internal var rescanRequested=false
 internal val imageWorker=Executors.newFixedThreadPool(2)
 internal val previews=object:android.util.LruCache<String,android.graphics.Bitmap>(
    (Runtime.getRuntime().maxMemory()/10).coerceAtMost(24L*1024*1024).toInt()){
    override fun sizeOf(key:String,value:android.graphics.Bitmap)=value.allocationByteCount
 }
 internal var previewEpoch=0
 internal var homePictures=emptyList<Long>()
 private var restorePages=true
 internal var importProgress=""
 internal var screen=""
 internal var refreshReviewPage:(()->Unit)?=null
 internal var homeDate=LocalDate.now()
 internal var shownPhoto:Long?=null
 internal val photoPicker=registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()){uris->
  if(uris.isNotEmpty()) importPhotos(uris,false)
 }
 private val mediaHandler=Handler(Looper.getMainLooper())
 private val recheckMedia=Runnable{if(alive&&::photos.isInitialized)reconcile()}
 private val albumObserver=object:ContentObserver(mediaHandler){
  override fun onChange(selfChange:Boolean){
   previewEpoch++; previews.evictAll()
   mediaHandler.removeCallbacks(recheckMedia)
   mediaHandler.postDelayed(recheckMedia,400)
  }
 }
 internal val prefs by lazy { getSharedPreferences("settings",0) }
 internal val worker=Executors.newSingleThreadExecutor()
 internal val navy get()=getColor(R.color.text_primary)
 internal val blue get()=getColor(R.color.accent)
 internal val muted get()=getColor(R.color.text_secondary)
 internal val line get()=getColor(R.color.divider)
 internal val surface get()=getColor(R.color.surface)
 internal val pale get()=getColor(R.color.surface_variant)
 internal val green get()=getColor(R.color.success)
 internal val red get()=getColor(R.color.error)
 internal lateinit var root:LinearLayout; internal lateinit var content:LinearLayout
 internal lateinit var pageHost: android.widget.FrameLayout
 internal var tab="合集"; internal var filter="全部"; internal var unclassifiedOnly=false; internal var exportId=0L; internal var alive=true
 // 只有二级页面接管返回；主页交回系统处理退出手势。
 private val pageBack = object : OnBackPressedCallback(false) {
     override fun handleOnBackPressed() {
         navigator.goBack()
     }
 }
 internal val navigator=PageNavigator()
 internal var currentBack: (() -> Unit)?
     get()=navigator.back
     set(value) {
         navigator.replaceBack(value)
         pageBack.isEnabled = value != null
     }
 internal val myCollectionNames:List<String> get() =
   (prefs.getStringSet("collections",emptySet()).orEmpty().sorted() +
    listOf("旅行","购物","学习","工作","重要") +
    uiData.items.filterNot { it.hidden }.flatMap(::collectionTags)).distinct().filterNot { it in smartCollectionNames }
 internal val offlinePlaces by lazy { OfflinePlaceNames(assets) }
 internal val smartCollectionNames=setOf("人物","风景","建筑","动物","美食","文字图片")

 override fun onCreate(savedInstanceState: Bundle?) {
     super.onCreate(savedInstanceState)
     intentHandled = savedInstanceState?.getBoolean("intentHandled") ?: false
     tab = savedInstanceState?.getString("activeTab") ?: if(intent.getBooleanExtra("open_assistant",false)) "搜索" else "合集"
     filter = savedInstanceState?.getString("libraryFilter") ?: "全部"
     unclassifiedOnly = savedInstanceState?.getBoolean("libraryUnclassified") == true
     exportId = savedInstanceState?.getLong("exportId") ?: 0L
     onBackPressedDispatcher.addCallback(this, pageBack)
     db = appContainer.store
     photos = appContainer.photos
     WindowCompat.setDecorFitsSystemWindows(window, false)
     WindowCompat.getInsetsController(window, window.decorView).apply {
         isAppearanceLightStatusBars = true
         isAppearanceLightNavigationBars = true
     }
     // 宿主内容视图只安装一次，异步页面切换只替换容器内的子视图。
     pageHost=android.widget.FrameLayout(this)
     setContentView(pageHost)
     frame(getString(R.string.loading), nav = false)
     lifecycleScope.launch {
         repeatOnLifecycle(Lifecycle.State.STARTED) {
             launch {
                 searchModel.state.map { it.copy(draft = "") }.distinctUntilChanged().collect { searchRenderer?.invoke(it) }
             }
             launch { detailModel.state.collect { detailRenderer?.invoke(it) } }
             launch { agentModel.state.map { it.copy(draft = "") }.distinctUntilChanged().collect { agentRenderer?.invoke(it) } }
             launch { editorModel.state.collect { editorRenderer?.invoke(it) } }
             launch {
                 DataChanges.changes.collect {
                     try {
                         val snapshot = withContext(Dispatchers.IO) {
                             if (!dataReady) db.localizeLabels()
                             dataReader.load()
                         }
                         val changed=restorePages || snapshot!=uiData
                         restorePages=false
                         uiData = snapshot
                         if (!dataReady) {
                             dataReady = true
                             if (screen == getString(R.string.loading)) {
                                 val id = savedInstanceState?.getLong("detailId", -1) ?: -1
                                 if (id > 0) detail(id)
                                 else render()
                             }
                             pendingReceive=null
                             if (!intentHandled) { intentHandled=true; receive(intent) }
                             if (editorModel.state.value.active && editorDialog == null) restoreEditor()
                         } else if (pendingReceive != null) {
                             val incoming=pendingReceive
                             pendingReceive=null
                             if (incoming!=null) { intentHandled=true; receive(incoming) }
                         } else if(changed) {
                             searchRenderer?.invoke(searchModel.state.value)
                             val offset = (content.parent as? android.widget.ScrollView)?.scrollY ?: 0
                             pageRefresh?.invoke()
                             (content.parent as? android.widget.ScrollView)?.post {
                                 (content.parent as? android.widget.ScrollView)?.scrollTo(0, offset)
                             }
                         }
                         delay(300)
                     } catch (cancelled: CancellationException) { throw cancelled }
                     catch (_: Exception) {
                         if (!dataReady) {
                             frame(getString(R.string.loading), nav = false)
                             subtle(content, getString(R.string.retry)) { DataChanges.committed() }
                         }
                     }
                 }
             }
         }
     }
 }
 override fun onNewIntent(i:Intent) {
  super.onNewIntent(i); setIntent(i)
  if(i.getBooleanExtra("open_assistant",false)) { tab="搜索";agentChat();return }
  pendingReceive=i
  DataChanges.committed()
 }
 override fun onSaveInstanceState(outState: Bundle) {
     outState.putString("activeTab", tab)
     outState.putBoolean("intentHandled",intentHandled)
     outState.putString("libraryFilter",filter)
     outState.putBoolean("libraryUnclassified",unclassifiedOnly)
     outState.putLong("exportId",exportId)
     detailModel.state.value.id?.takeIf { screen == "记忆详情" }?.let { outState.putLong("detailId", it) }
     super.onSaveInstanceState(outState)
 }
 // 页面可见时监听媒体库变化，与停止时注销配对。
 override fun onStart(){
  super.onStart()
  if (searchRenderer != null && !searchModel.state.value.request.landing) searchModel.activate()
  if (agentRenderer != null) agentModel.revalidate()
  if (detailRenderer != null) detailModel.state.value.id?.let(detailModel::load)
  runCatching{contentResolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,true,albumObserver)}
 }
 override fun onStop(){
  agentModel.hide()
  searchModel.deactivate()
  searchRenderer?.invoke(searchModel.state.value)
  detailModel.deactivate()
  detailRenderer?.invoke(detailModel.state.value)
  restorePages=true
  previewEpoch++; previews.evictAll()
  uiData = UiDataSnapshot()
  if (pageRefresh != null) content.removeAllViews()
  mediaHandler.removeCallbacks(recheckMedia)
  contentResolver.unregisterContentObserver(albumObserver)
  super.onStop()
 }
 override fun onResume(){
  super.onResume()
  if(agentRenderer!=null && chatWasReady!=chatReady()) agentChat()
  if(::db.isInitialized){
   if(PhotoGroupingWorker.optedIn(this,PhotoGroupingWorker.PLACE)&&!PhotoGroupingWorker.hasLocation(this))
    performData({ photoGroupRepository.setEnabled(PhotoGroupingWorker.PLACE,false) })
   reconcile()
   schedulePhotoGrouping()
  }
 }
 override fun onDestroy(){
  alive=false
  editorDialog?.setOnDismissListener(null); editorDialog?.dismiss(); editorDialog=null
  searchRenderer=null; detailRenderer=null; editorRenderer=null; pageRefresh=null
  imageWorker.shutdownNow(); worker.shutdownNow(); super.onDestroy()
 }

 internal fun visibleItems(): List<Memory> {
  val grants=photos.manualGrants()
  return uiData.items.filter { photos.accessible(it,grants,includeUnavailable=true) }
 }
 // 文件选择器返回后再次检查访问权，避免导出已撤销授权的内容。
 internal val exportDocument = registerForActivityResult(
     ActivityResultContracts.CreateDocument("text/plain")
 ) { destination ->
     if (destination == null) return@registerForActivityResult
     val id = exportId
     performData({
         val text = appContainer.items.export(id)
         checkNotNull(contentResolver.openOutputStream(destination)).bufferedWriter().use { it.write(text) }
     }) { toast(getString(R.string.export_done)) }
 }

 // 部分授权不能开启全库索引，仍允许通过选择器导入。
 internal val albumPermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
  if(photos.fullPermission())startAlbum()
  else {
   toast(if(photos.partialPermission())getString(R.string.main_activity_text_002) else getString(R.string.main_activity_text_003))
   if(screen=="设置与隐私")settings()
  }
 }
 internal val extras by lazy { MemoryExtras(db) }
 internal val locationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
  if (granted) performData({ photoGroupRepository.setEnabled(PhotoGroupingWorker.PLACE,true) })
  else toast(getString(R.string.main_activity_text_004))
  if (screen == "地点") groupedPhotos(PhotoGroupingWorker.PLACE)
 }
 internal val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
  if (!granted) toast(getString(R.string.main_activity_text_005))
 }
 internal var groupWork: androidx.lifecycle.LiveData<List<androidx.work.WorkInfo>>? = null

 internal fun accessibleMemories(): List<Memory> = visibleItems().filter { photos.accessible(it) }

 internal fun askName(title: String, initial: String = "", save: (String) -> Unit) {
  val input = EditText(this).apply { setSingleLine(); setText(initial); setSelectAllOnFocus(true) }
  val dialog = AlertDialog.Builder(this).setTitle(title).setView(input).setNegativeButton(getString(R.string.detail_screen_text_020), null)
   .setPositiveButton(getString(R.string.detail_screen_text_021), null).show()
  dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
   val name = input.text.toString().trim()
   if (name.isBlank()) input.error = getString(R.string.main_activity_text_006)
   else { dialog.dismiss(); save(name) }
  }
 }

}
