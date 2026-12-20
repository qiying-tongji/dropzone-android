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
    val ai = com.bitocean.dropzone.ai.AiFeature(context.applicationContext, store, photos)
    // 精准搜索只做本地字段匹配，不启动模型，也不混入对话状态。
    val traditionalSearchService: SearchOperations = SearchService(SqliteMemoryRepository(store, photos),
        object : VisualSearchGateway {
            override fun state() = VisualSearchState()
            override fun merge(hits: List<Search.Match>, snapshot: MemorySnapshot,
                query: Search.Query, request: SearchRequest) = hits
            override fun setEnabled(enabled: Boolean) = Unit
        }, AndroidSearchTokenizer())
    val searchService: SearchOperations = SearchService(
        SqliteMemoryRepository(store, photos),
        object : VisualSearchGateway {
            override fun state() = if(ai.enabled)VisualSearchState() else VisualSearchState(visual.status(), visual.canEnable, visual.enabled)
            override fun merge(hits: List<Search.Match>, snapshot: MemorySnapshot,
                               query: Search.Query, request: SearchRequest): List<Search.Match> {
                if(ai.enabled)return hits
                visual.schedule()
                return visual.merge(hits, snapshot.items, query, request.kind, request.tag)
            }
            override fun setEnabled(enabled: Boolean) {
                if (enabled) visual.enable() else visual.clear()
            }
        },
        AndroidSearchTokenizer(),
        ai = com.bitocean.dropzone.ai.AiSearchGateway(ai)
    )
    // 会话界面后续接入；实际模型和真实资料工具先通过相同的核心安全边界装配。
    val agentSessions by lazy { com.bitocean.dropzone.ai.PersistentAgentSessions(context.applicationContext) }
    val agent by lazy { com.bitocean.dropzone.ai.MemoryAgent(
        com.bitocean.dropzone.ai.LiteRtAgentModel(ai.runtime),
        com.bitocean.dropzone.ai.SearchAgentMemorySource(searchService,SqliteMemoryRepository(store,photos),
            com.bitocean.dropzone.ai.LocalPhotoEvidenceReader(ai)::review),agentSessions) }
    val assistant by lazy { com.bitocean.dropzone.ai.LocalSearchAssistant(ai,agentSessions,agent) }
    val conversations by lazy { com.bitocean.dropzone.ai.LocalConversationBackend(context.applicationContext, ai, agentSessions, agent) }
    val cloudPayloadBuilder by lazy { com.bitocean.dropzone.ai.LocalCloudPayloadBuilder }
    val cloudConsentGuard by lazy {
        com.bitocean.dropzone.ai.OutboundConsentGuard(
            access = { refId ->
                val item = ai.memories.snapshot().items.firstOrNull { it.id.toString() == refId }
                if (item == null || item.hidden || !ai.memories.readable(item)) null
                else com.bitocean.dropzone.ai.EvidenceAccess(
                    com.bitocean.dropzone.ai.EvidenceRef(refId, ai.memories.revision(item)),
                    com.bitocean.dropzone.ai.CloudPrivacy.RequireApproval)
            },
            currentGeneration = { sessionId -> agentSessions.generation(sessionId) }
        )
    }
    val cloudEnhancement by lazy {
        com.bitocean.dropzone.ai.CloudEnhancementService(ai,agentSessions,cloudPayloadBuilder,cloudConsentGuard)
    }
}
