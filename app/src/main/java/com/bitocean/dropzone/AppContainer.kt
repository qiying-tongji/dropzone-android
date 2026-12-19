// 应用级依赖容器统一创建并复用数据库、读模型和检索服务。
package com.bitocean.dropzone

internal class AppContainer(context: android.content.Context) {
    val store = Store(context.applicationContext)
    val photos = PhotoLibrary(context.applicationContext, store)
    val visual = VisualSearch(context.applicationContext, store, photos)
    val imports = ImportRepository(context.applicationContext, store, photos)
    val reminders = ReminderRepository(context.applicationContext, store, photos)
    val groups = PhotoGroupRepository(context.applicationContext, store, photos)
    val readModels = UiDataRepository(store, photos)
    val items: ItemRepository = SqliteItemRepository(store.appContext, store, photos)
    val searchService: SearchOperations = SearchService(
        SqliteMemoryRepository(store, photos),
        object : VisualSearchGateway {
            override fun state() = VisualSearchState(visual.status(), visual.canEnable, visual.enabled)
            override fun merge(hits: List<Search.Match>, snapshot: MemorySnapshot,
                               query: Search.Query, request: SearchRequest): List<Search.Match> {
                visual.schedule()
                return visual.merge(hits, snapshot.items, query, request.kind, request.tag)
            }
            override fun setEnabled(enabled: Boolean) {
                if (enabled) visual.enable() else visual.clear()
            }
        },
        AndroidSearchTokenizer()
    )
}
