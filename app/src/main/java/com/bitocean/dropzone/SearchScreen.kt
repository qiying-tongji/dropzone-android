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

private fun MainActivity.searchIntro() {
    gap(content, (resources.configuration.screenHeightDp / 5).coerceIn(16,170))
    val brand = col(content).apply { gravity = Gravity.CENTER }
    icon(brand,R.drawable.ic_sands,68,Color.WHITE).apply {
        background = shape(navy,22)
        setPadding(dp(16),dp(16),dp(16),dp(16))
    }
    gap(brand,12)
    txt(brand,"DropZone",28,true,navy,Gravity.CENTER)
    gap(brand,6)
    txt(brand,getString(R.string.search_screen_text_001),14,false,muted,Gravity.CENTER)
    gap(content,32)
}

private fun MainActivity.searchSuggestions() {
    for (sample in listOf(getString(R.string.search_screen_text_002), getString(R.string.search_screen_text_003), "旅行")) {
        txt(content,sample,13,false,muted).apply {
            background = shape(pale,24)
            setPadding(dp(18),dp(12),dp(18),dp(12))
            setOnClickListener { searchModel.draft(sample); searchModel.submit(); traditionalSearch() }
        }
        gap(content,8)
    }
    txt(content,getString(R.string.search_screen_text_004),12,false,muted,Gravity.CENTER)
    gap(content,24)
}


internal fun MainActivity.traditionalSearch(restoreOffset: Int = 0, restoreCount: Int = 0) {
    tab = "搜索"
    val scroll = frame(getString(R.string.agent_exact), back=true, backAction={search()})
    txt(content,getString(R.string.document_search_intro),13,false,muted)
    val modes=row(content)
    chip(modes,getString(R.string.document_keywords),!searchModel.semantic) {
        searchModel.useSearch(appContainer.traditionalSearchService,false);traditionalSearch()
    }
    if(localAi.enabled) chip(modes,getString(R.string.document_semantic),searchModel.semantic) {
        searchModel.useSearch(appContainer.searchService,true);traditionalSearch()
    }
    val state = searchModel.state.value
    val request = state.request
    val landing = request.landing
    if (restoreCount > 0) searchModel.position(restoreOffset, restoreCount)
    if (landing) searchIntro()
  val box=col(content).apply{setPadding(dp(12),dp(4),dp(7),dp(4));background=shape(Color.WHITE,22,line)}
  val input=EditText(this).apply{
   hint=getString(R.string.search_screen_text_005);setText(state.draft);textSize=14f;setTextColor(navy);setHintTextColor(muted)
   background=null;setSingleLine();imeOptions=android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
  }
  input.addTextChangedListener(object : android.text.TextWatcher {
      override fun beforeTextChanged(text: CharSequence?, start: Int, count: Int, after: Int) = Unit
      override fun onTextChanged(text: CharSequence?, start: Int, before: Int, count: Int) {
          searchModel.draft(text.toString())
      }
      override fun afterTextChanged(text: android.text.Editable?) = Unit
  })
  fun submit() { searchModel.submit(); traditionalSearch() }
  input.setOnEditorActionListener{_,_,_->submit();true}
  val bar=if(landing) {
      box.addView(input,LinearLayout.LayoutParams(-1,dp(44)))
      row(box).apply {
          icon(this,R.drawable.ic_link,42,muted) { importPage() }.apply {
              contentDescription=getString(R.string.home_screen_text_006)
              setPadding(dp(10),dp(10),dp(10),dp(10))
          }
          addView(Space(context),LinearLayout.LayoutParams(0,1,1f))
      }
  } else row(box).apply {
      icon(this,R.drawable.ic_search,20,navy)
      addView(input,LinearLayout.LayoutParams(0,dp(44),1f))
  }
  txt(bar,"↑",20,true,Color.WHITE,Gravity.CENTER).apply{contentDescription="搜索";background=shape(navy,22);layoutParams=LinearLayout.LayoutParams(dp(42),dp(42));setOnClickListener{submit()}}
  gap(content,12)
  val dates=request.query(LocalDate.now()).dates
  if(landing) searchSuggestions()
  val filters=HorizontalScrollView(this).apply{isHorizontalScrollBarEnabled=false}
  val chips=row()
  listOf("全部","照片","链接","文字","日记","事件").forEach{name->
   chip(chips,name,request.kind==kinds[name]){searchModel.submit(kinds[name]);traditionalSearch()}
  }
  filters.addView(chips);content.addView(filters);gap(content,8)
  val extras=row(content)
  chip(extras,dates?.let{if(it.start==it.endInclusive)it.start.toString() else getString(R.string.search_screen_text_006, it.start, it.endInclusive)}?:getString(R.string.search_screen_text_007),dates!=null){
   editSearchFilters(dates)
  }
  chip(extras,request.tag.ifBlank{getString(R.string.search_screen_text_008)},request.tag.isNotBlank()){editSearchFilters(dates)}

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
                subtle(header,"打开本地 AI 模型设置") {
                    startActivity(android.content.Intent(this, com.bitocean.dropzone.ai.LocalModelsActivity::class.java))
                }
            }
        }
        list.view.visibility=if(state.result!=null && !state.request.landing)android.view.View.VISIBLE else android.view.View.GONE
        when(state.phase) {
            SearchPhase.Loading -> {
                list.submit(result?.hits.orEmpty().map { MemoryListRow(it.item,it.evidence,!result?.events?.get(it.item.id).isNullOrEmpty()) })
                txt(header,getString(if(result==null)R.string.loading else R.string.ai_search_running),13,false,muted)
            }
            SearchPhase.Error -> { list.submit(emptyList()); subtle(header,getString(R.string.retry)){searchModel.refresh()} }
            SearchPhase.Ready -> {
                val hits=result?.hits.orEmpty()
                list.submit(hits.map { MemoryListRow(it.item,it.evidence,!result?.events?.get(it.item.id).isNullOrEmpty()) })
                if(!state.request.landing) {
                    txt(header,getString(R.string.result_count,hits.size),13,false,muted)
                    result?.warning?.let { txt(header,it,13,false,muted) }
                    if(hits.isEmpty())txt(header,getString(R.string.no_results),14,false,muted)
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
