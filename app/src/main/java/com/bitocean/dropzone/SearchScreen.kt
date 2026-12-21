// 搜索页面只展示状态、收集输入和转发操作；检索流程由服务负责。
package com.bitocean.dropzone

import android.app.AlertDialog
import android.graphics.Color
import android.view.Gravity
import android.widget.*
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.Lifecycle
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val kinds = mapOf("全部" to null, "照片" to "photo", "链接" to "link",
    "文字" to "text", "日记" to "journal", "事件" to "event")

internal fun MainActivity.chatReady() = localAi.enabled &&
    localAi.runtime.present(com.bitocean.dropzone.ai.ModelKind.Generation) &&
    localAi.runtime.present(com.bitocean.dropzone.ai.ModelKind.Embedding)

internal fun MainActivity.search() {
    searchModel.useSearch(appContainer.traditionalSearchService,false)
    traditionalSearch()
}

private fun MainActivity.recentQueries():List<String> {
    val json=org.json.JSONArray(prefs.getString("recentQueries","[]"))
    return List(json.length()){ json.getString(it) }
}

private fun MainActivity.searchSuggestions() {
    val recent=recentQueries()
    val heading=row(content)
    txt(heading,"最近搜索",17,true).apply {
        gravity=Gravity.CENTER_VERTICAL
        layoutParams=LinearLayout.LayoutParams(0,dp(48),1f)
    }
    if(recent.isEmpty()) txt(content,"搜索过的关键词会出现在这里",14,false,muted)
    else {
        txt(heading,"清空",14,false,blue,Gravity.CENTER).apply {
            minHeight=dp(48);minWidth=dp(48)
            setOnClickListener { prefs.edit().remove("recentQueries").apply();traditionalSearch() }
        }
        val strip=row()
        content.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled=false;addView(strip) })
        recent.forEach { term ->
            chip(strip,term){searchModel.draft(term);searchModel.submit();traditionalSearch()}.apply {
                maxWidth=dp(160);maxLines=1;ellipsize=android.text.TextUtils.TruncateAt.END
            }
        }
    }
    val items=visibleItems().filterNot { it.hidden }
    val groups=(smartCollectionNames+myCollectionNames).distinct().mapNotNull { name ->
        val matches=collectionItems(name,items)
        if(matches.isEmpty())null else name to matches
    }.sortedByDescending { it.second.size }.take(4)
    if(groups.isNotEmpty()){
        section("常用分类")
        groups.chunked(2).forEach { pair ->
            val strip=row(content)
            repeat(2){ i ->
                val cell=row(strip).apply {layoutParams=LinearLayout.LayoutParams(0,-2,1f).apply{setMargins(dp(3),dp(4),dp(3),dp(4))}}
                pair.getOrNull(i)?.let { (name,matches) ->
                    cell.background=shape(Color.WHITE,14,line)
                    cell.setPadding(dp(8),dp(8),dp(8),dp(8))
                    matches.firstOrNull { it.kind=="photo" }?.let { thumbnail(cell,it,46,46,9) }
                    val label=col(cell).apply {setPadding(dp(10),0,0,0)}
                    txt(label,name,15,true).maxLines=1
                    txt(label,matches.size.toString()+" 项",13,false,muted)
                    cell.setOnClickListener { showCollection(name){traditionalSearch()} }
                }
            }
        }
    }
    gap(content,16)
    val ai=row(content).apply {
        background=shape(pale,16);setPadding(dp(16),dp(16),dp(16),dp(16))
        setOnClickListener { agentChat() }
    }
    val info=col(ai).apply {layoutParams=LinearLayout.LayoutParams(0,-2,1f)}
    txt(info,"✦  问问 AI",17,true,blue)
    gap(info,5)
    txt(info,if(chatReady()) "用一句话描述你想找的记忆" else "对话需要先在设置中下载并开启相关功能",13,false,muted)
    txt(ai,"›",22,true,blue)
}

internal fun MainActivity.traditionalSearch(restoreOffset: Int = 0, restoreCount: Int = 0) {
    tab = "搜索"
    val state=searchModel.state.value
    val request=state.request
    val landing=request.landing
    fun reset(){searchModel.resetSearch();search()}
    frame("搜索",back=!landing,backAction={reset()})
    val dates=request.query(LocalDate.now()).dates
    topAction(if(dates!=null || request.tag.isNotBlank()) "已筛选" else "筛选"){ editSearchFilters(dates) }
    if (restoreCount > 0) searchModel.position(restoreOffset, restoreCount)
    val box=col(content).apply{setPadding(dp(12),dp(4),dp(5),dp(4));background=shape(Color.WHITE,24,line)}
  val input=EditText(this).apply{
   hint="搜索照片、日记、事件…";setText(state.draft);textSize=14f;setTextColor(navy);setHintTextColor(muted)
   background=null;setSingleLine();imeOptions=android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
  }
  input.addTextChangedListener(object : android.text.TextWatcher {
      override fun beforeTextChanged(text: CharSequence?, start: Int, count: Int, after: Int) = Unit
      override fun onTextChanged(text: CharSequence?, start: Int, before: Int, count: Int) {
          searchModel.draft(text.toString())
      }
      override fun afterTextChanged(text: android.text.Editable?) = Unit
  })
  fun submit() {
      val term=input.text.toString().trim()
      if(term.isNotEmpty() && term.length<=100){
          val recent=(listOf(term)+recentQueries()).distinct().take(8)
          prefs.edit().putString("recentQueries",org.json.JSONArray(recent).toString()).apply()
      }
      searchModel.submit()
      traditionalSearch()
  }
  input.setOnEditorActionListener{_,_,_->submit();true}
  val bar=row(box)
  icon(bar,R.drawable.ic_search,22,muted)
  bar.addView(input,LinearLayout.LayoutParams(0,dp(48),1f))
  txt(bar,"搜索",15,true,Color.WHITE,Gravity.CENTER).apply{
      background=shape(navy,22);layoutParams=LinearLayout.LayoutParams(dp(62),dp(44));setOnClickListener{submit()}
  }
  gap(content,12)
  val chips=row(content)
  listOf("全部","照片","链接","日记","事件","文字").forEach{name->
      val selected=request.kind==kinds[name]
      txt(chips,name,14,selected,if(selected) Color.WHITE else navy,Gravity.CENTER).apply{
          layoutParams=LinearLayout.LayoutParams(0,dp(40),1f)
          if(selected)background=shape(blue,20)
          isSelected=selected
          setOnClickListener {searchModel.submit(kinds[name]);traditionalSearch()}
      }
  }
  gap(content,8)
  if(landing) {
      searchSuggestions()
      pageRefresh={traditionalSearch()}
      return
  }
  if(dates!=null || request.tag.isNotBlank()) {
      subtle(content,"清除日期和标签筛选"){searchModel.filters(null,"");traditionalSearch()}
  }
  if(request.text.isNotBlank() && localAi.enabled && localAi.runtime.present(com.bitocean.dropzone.ai.ModelKind.Embedding)){
      content.addView(CheckBox(this).apply {
          text="按意思查找相关内容";setTextColor(navy);isChecked=searchModel.semantic
          setOnCheckedChangeListener { _,enabled ->
              searchModel.useSearch(if(enabled)appContainer.searchService else appContainer.traditionalSearchService,enabled)
              traditionalSearch()
          }
      })
  }
    val results = col(content)
    // 宿主统一管理生命周期订阅，页面只绑定当前视图。
    val binding=SearchResultsBinding(this,results)
    searchRenderer = { current -> binding.render(current) }
    searchRenderer?.invoke(searchModel.state.value)
    if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) searchModel.activate()
}

// 结果容器与适配器随页面创建一次；状态变化通过 DiffUtil 更新行。
private class SearchResultsBinding(private val activity:MainActivity,parent:LinearLayout) {
    private val header=activity.col(parent)
    private val list=MemoryListController(activity,parent,{ row,related ->
        activity.searchModel.open(row.item.id,related) { latest,events ->
            val back={activity.traditionalSearch()}
            if(!related) activity.detail(latest.item.id,latest.evidence,back)
            else if(events.size==1) activity.detail(events.single().id,back=back,focusRelations=true)
            else AlertDialog.Builder(activity).setTitle(activity.getString(R.string.choose_event))
                .setItems(events.map { "${it.title} · ${it.dateLabel}" }.toTypedArray()) { _,index ->
                    activity.searchModel.open(latest.item.id,true) { _,fresh ->
                        fresh.firstOrNull { it.id==events[index].id }?.let {
                            activity.detail(it.id,back=back,focusRelations=true)
                        }
                    }
                }.setNegativeButton(activity.getString(R.string.cancel),null).show()
        }
    },anchor=activity.searchModel.listAnchor,scrolled=activity.searchModel::viewport)

    init {
        if(activity.searchModel.state.value.request.kind=="photo")list.enableGallery()
    }
    fun render(state:SearchUiState) = with(activity) {
        header.removeAllViews()
        val result=state.result
        result?.visual?.let { visual ->
            visual.message?.let { txt(header,it,12,false,muted) }
            if(visual.enabled)subtle(header,getString(R.string.disable_visual)){searchModel.visualEnabled(false)}
            else if(visual.canEnable)subtle(header,getString(R.string.enable_visual)) {
                AlertDialog.Builder(this).setTitle(getString(R.string.enable_visual))
                    .setMessage(getString(R.string.visual_privacy))
                    .setNegativeButton(getString(R.string.cancel),null)
                    .setPositiveButton(getString(R.string.enable)) { _,_ -> searchModel.visualEnabled(true) }.show()
            }
        }
        state.message?.let { txt(header,it,13,false,muted) }
        result?.ai?.let {
            txt(header,it.message,12,false,muted)
            if (it.message.contains("未导入") || it.message.contains("未开启")) {
                subtle(header,"打开智能搜索设置") {
                    startActivity(android.content.Intent(this, com.bitocean.dropzone.ai.LocalModelsActivity::class.java))
                }
            }
        }
        list.view.visibility=if(state.result!=null && !state.request.landing)android.view.View.VISIBLE else android.view.View.GONE
        when(state.phase) {
            SearchPhase.Loading -> {
                list.submit(result?.hits.orEmpty().map { MemoryListRow(it.item,it.evidence.takeIf { state.request.text.isNotBlank() },!result?.events?.get(it.item.id).isNullOrEmpty()) })
                txt(header,getString(if(result==null || !searchModel.semantic)R.string.loading else R.string.ai_search_running),13,false,muted)
            }
            SearchPhase.Error -> { list.submit(emptyList()); subtle(header,getString(R.string.retry)){searchModel.refresh()} }
            SearchPhase.Ready -> {
                val hits=result?.hits.orEmpty()
                list.submit(hits.map { MemoryListRow(it.item,it.evidence.takeIf { state.request.text.isNotBlank() },!result?.events?.get(it.item.id).isNullOrEmpty()) })
                if(!state.request.landing) {
                    txt(header,getString(R.string.result_count,hits.size),13,false,muted)
                    result?.warning?.let { txt(header,it,13,false,muted) }
                    if(hits.isEmpty()){
                        txt(header,"没有找到相关资料，试试更短的关键词",14,false,muted)
                        subtle(header,"清空搜索和筛选"){ searchModel.resetSearch();search() }
                    }
                }
            }
        }
    }
}

private fun MainActivity.editSearchFilters(dates:ClosedRange<LocalDate>?){
  val form=col().apply{setPadding(dp(20),dp(8),dp(20),0)}
  fun field(hint:String,value:String)=EditText(this).apply{this.hint=hint;setText(value);setSingleLine();form.addView(this)}
  val from=field(getString(R.string.search_screen_text_009),dates?.start?.toString().orEmpty())
  val to=field(getString(R.string.search_screen_text_010),dates?.endInclusive?.toString().orEmpty())
  val tag=field(getString(R.string.search_screen_text_008),searchModel.state.value.request.tag)
  val dialog=AlertDialog.Builder(this).setTitle(getString(R.string.search_screen_text_011)).setView(form)
   .setNegativeButton(getString(R.string.detail_screen_text_020),null).setNeutralButton(getString(R.string.search_screen_text_012)){_,_->
    searchModel.filters(null, ""); traditionalSearch()
   }.setPositiveButton(getString(R.string.search_screen_text_013),null).create()
  dialog.setOnShowListener{
   dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{
    val start=runCatching{LocalDate.parse(from.text.toString().trim())}.getOrNull()
    val end=runCatching{LocalDate.parse(to.text.toString().trim())}.getOrNull()
    if(from.text.isNotBlank()&&start==null){from.error=getString(R.string.search_screen_text_014);return@setOnClickListener}
    if(to.text.isNotBlank()&&end==null){to.error=getString(R.string.search_screen_text_014);return@setOnClickListener}
    if(start!=null&&end!=null&&start>end){to.error=getString(R.string.search_screen_text_015);return@setOnClickListener}
    val selectedDates=if(start==null&&end==null)null else (start?:LocalDate.MIN)..(end?:LocalDate.MAX)
    searchModel.filters(selectedDates, tag.text.toString())
    dialog.dismiss();traditionalSearch()
   }
  }
  dialog.show()
 }
