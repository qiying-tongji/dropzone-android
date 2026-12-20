// 将真实模型运行时适配到业务契约；前缀、上下文、视觉描述均不依赖页面或数据库。
package com.bitocean.dropzone.ai

internal class LiteRtEmbeddingGateway(private val runtime: ModelRuntimeManager) : LocalEmbeddingGateway {
    override val profile = LocalModelProfile("google/embeddinggemma-2", ModelCatalog.embedding.fileName,
        ModelCatalog.embedding.revision, "litertlm-0.21.0-cpu", 768)
    override suspend fun text(text: String) = runtime.embed(text = text)
    override suspend fun image(bytes: ByteArray) = runtime.embed(image = bytes)
    suspend fun query(query: String) = text("task: search result | query: " + SearchDocumentBuilder.bound(query, 400))
}

internal class LiteRtVisionGateway(private val runtime: ModelRuntimeManager) : LocalVisionGateway {
    override suspend fun describe(image: ByteArray): VisualObservation = describe(image){}
    suspend fun describe(image:ByteArray,validateSource:()->Unit):VisualObservation = observe(image,
        "用中文简要描述图中可见内容和文字，最多120字。不猜测人物身份、关系或精确地点；看不清请明确说明。",validateSource)
    override suspend fun inspect(image: ByteArray, question: String): VisualObservation {
        return observe(image,question){}
    }
    suspend fun inspect(image:ByteArray,question:String,validateSource:()->Unit):VisualObservation =
        observe(image,question,validateSource)
    private suspend fun observe(image:ByteArray,question:String,validateSource:()->Unit):VisualObservation {
        val output = runtime.generate("只输出完整JSON：{\"description\":\"中文观察\",\"uncertainties\":[\"不确定项\"]}。"+
            SearchDocumentBuilder.bound(question, 1500), image, outputTokens = 384,validateSource=validateSource)
        check(output.calls.isEmpty() && output.text.isNotBlank()) { "视觉回答无效" }
        val json=org.json.JSONObject(output.text.trim())
        val description=json.getString("description")
        require(description.isNotBlank())
        val uncertain=json.getJSONArray("uncertainties")
        return VisualObservation(description,(0 until uncertain.length()).map{uncertain.getString(it)}+"模型观察未经人工核实")
    }
}
