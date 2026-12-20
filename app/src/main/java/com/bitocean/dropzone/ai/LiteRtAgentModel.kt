// 把真实模型工具请求转为受限动作；模型不执行工具，最终答案只接受当前有效证据编号。
package com.bitocean.dropzone.ai

import com.google.ai.edge.litertlm.OpenApiTool
import com.google.ai.edge.litertlm.tool
import org.json.JSONArray
import org.json.JSONObject

internal object LocalToolCodec {
    fun decode(name:String,args:Map<String,Any?>,context:AgentContext):AgentDecision = when(name) {
        "search_memories" -> {
            require(args.keys.all{it in setOf("query","source","date")})
            val query=args["query"] as? String ?: error("检索词缺失")
            require(query.isNotBlank() && query.length<=200)
            val source=args["source"]?.let { require(it is String && it.length<=80);it }
            val date=args["date"]?.let { require(it is String);java.time.LocalDate.parse(it);it }
            AgentDecision.Search(AgentQuery(query,source,date))
        }
        "read_memories" -> {
            require(args.keys==setOf("ids"))
            val ids=args["ids"] as? List<*> ?: error("读取编号缺失")
            require(ids.isNotEmpty() && ids.size<=5 && ids.all{it is String})
            AgentDecision.Read(ids.map { id -> context.evidence.singleOrNull{it.ref.id==id}?.ref ?: error("非法证据编号") }.distinct())
        }
        "ask_user" -> {
            require(args.keys==setOf("question"))
            val question=args["question"] as? String ?: error("追问缺失")
            require(question.isNotBlank() && question.length<=300)
            AgentDecision.AskUser(question)
        }
        "finish" -> { require(args.isEmpty());AgentDecision.Finish }
        else -> error("禁止的工具")
    }
}

internal class LiteRtAgentModel(private val runtime:ModelRuntimeManager):AgentDecisionModel {
    override suspend fun decide(context:AgentContext):AgentDecision {
        val result=runtime.generate("先检索和阅读需要的资料，有歧义则追问，有足够证据则结束。只调用一个工具。\n"+payload(context),
            tools=listOf(
                definition("search_memories","搜索本地记忆，source 可选，支持 photo/text/link/event/journal/chat/contact/web 或更细子类型","""{"query":{"type":"string"},"source":{"type":"string"},"date":{"type":"string"}}""","\"query\""),
                definition("read_memories","读取已知编号的本地资料","""{"ids":{"type":"array","items":{"type":"string"}}}""","\"ids\""),
                definition("ask_user","请求用户补充条件","""{"question":{"type":"string"}}""","\"question\""),
                definition("finish","已有足够证据，可以生成答案","{}","")),outputTokens=256)
        require(result.calls.size==1) { "模型没有返回唯一合法工具调用" }
        val call=result.calls.single()
        return LocalToolCodec.decode(call.name,call.arguments,context)
    }
    override suspend fun compose(context:AgentContext):AgentAnswer {
        require(context.evidence.isNotEmpty()) { "没有证据，不能编造答案" }
        val result=runtime.generate("只依据证据回答，用途是检索总结或任务建议。建议与原始事实分开；条件不足明确说明。"+
            "只输出完整JSON：{\"answer\":\"中文答案\",\"sources\":[\"引用编号\"]}。\n"+payload(context),outputTokens=1024)
        require(result.calls.isEmpty())
        val json=JSONObject(result.text.trim())
        val answer=json.getString("answer")
        val ids=json.getJSONArray("sources")
        require(answer.isNotBlank() && ids.length() in 1..context.evidence.size)
        val sources=(0 until ids.length()).map { index ->
            context.evidence.singleOrNull{it.ref.id==ids.getString(index)}?.ref ?: error("模型引用了未知资料")
        }.distinct()
        return AgentAnswer(answer,sources)
    }
    private fun definition(name:String,description:String,properties:String,required:String)=tool(object:OpenApiTool {
        override fun getToolDescriptionJsonString()="""{"name":"$name","description":"$description","parameters":{"type":"object","properties":$properties,"required":[$required]}}"""
        override fun execute(paramsJsonString:String):String=error("禁止自动执行工具")
    })
    /** 结构化字段保持完整；超预算时删减证据数量，而不是截断 JSON 或偷带全部历史。 */
    private fun payload(context:AgentContext):String {
        val json=JSONObject().put("goal",SearchDocumentBuilder.bound(context.goal,500))
            .put("messages",JSONArray(context.messages.takeLast(2).map{SearchDocumentBuilder.bound(it,120)}))
        val evidence=context.evidence.takeLast(10).toMutableList()
        while(true) {
            json.put("evidence",JSONArray(evidence.map { JSONObject().put("id",it.ref.id)
                .put("text",SearchDocumentBuilder.bound(it.text,120)).put("source",it.source.take(40)) }))
            if(json.toString().toByteArray().size<=1500)return json.toString()
            require(evidence.isNotEmpty()) { "任务超过本地输入预算" };evidence.removeAt(0)
        }
    }
}
