// 把真实模型工具请求转为受限动作；模型不执行工具，最终答案只接受当前有效证据编号。
package com.bitocean.dropzone.ai

import com.google.ai.edge.litertlm.OpenApiTool
import com.google.ai.edge.litertlm.tool
import org.json.JSONArray


internal object LocalToolCodec {
    const val MaxRead=1
    private fun expect(valid:Boolean,code:String) { if(!valid) throw ModelContractException(code) }
    fun decode(name:String,args:Map<String,Any?>,context:AgentContext):AgentDecision = when(name) {
        "search_memories" -> {
            expect(args.keys.all { it in setOf("query","source","date") },"TOOL_EXTRA_FIELDS")
            val query=args["query"] as? String ?: throw ModelContractException("TOOL_QUERY_TYPE")
            expect(query.isNotBlank() && query.length<=200,"TOOL_QUERY_LENGTH")
            fun optional(key:String):String? {
                val value=args[key]
                if(value==null || value==org.json.JSONObject.NULL) return null
                expect(value is String,"TOOL_${key.uppercase()}_TYPE")
                return (value as String).trim().takeIf { it.isNotEmpty() }
            }
            val source=optional("source")
            expect(source==null || (source.length<=80 && Regex("(photo|text|link|event|journal|chat|contact|web)(\\.[a-z0-9_-]+)*").matches(source)),"TOOL_SOURCE_VALUE")
            val date=optional("date")
            if(date!=null) {
                expect(Regex("\\d{4}-\\d{2}-\\d{2}").matches(date),"TOOL_DATE_FORMAT")
                try { java.time.LocalDate.parse(date) } catch(_:java.time.DateTimeException) { throw ModelContractException("TOOL_DATE_FORMAT") }
            }
            AgentDecision.Search(AgentQuery(query.trim(),source,date))
        }
        "read_memories" -> {
            expect(args.keys==setOf("ids"),"TOOL_READ_FIELDS")
            val ids=args["ids"] as? List<*> ?: throw ModelContractException("TOOL_IDS_TYPE")
            expect(ids.isNotEmpty() && ids.size<=MaxRead,"TOOL_IDS_COUNT")
            expect(ids.all { it is String },"TOOL_ID_TYPE")
            AgentDecision.Read(ids.map { id -> context.evidence.singleOrNull { it.ref.id==id }?.ref
                ?: throw ModelContractException("TOOL_ID_UNKNOWN") }.distinct())
        }
        "ask_user" -> {
            expect(args.keys==setOf("question"),"TOOL_ASK_FIELDS")
            val question=args["question"] as? String ?: throw ModelContractException("TOOL_QUESTION_TYPE")
            expect(question.isNotBlank() && question.length<=300,"TOOL_QUESTION_LENGTH")
            AgentDecision.AskUser(question.trim())
        }
        "finish" -> { expect(args.isEmpty(),"TOOL_FINISH_FIELDS");AgentDecision.Finish }
        else -> throw ModelContractException("TOOL_UNKNOWN")
    }
}
internal class LiteRtAgentModel(private val runtime:ModelRuntimeManager):AgentDecisionModel {
    override suspend fun decide(context:AgentContext):AgentDecision {
        var correction:String?=null
        for(attempt in 0..1) {
            try { return decideOnce(context,correction) }
            catch(error:AiStageException) {
                if(attempt==1 || error.cause !is ModelContractException) throw error
                correction=error.failure.code
                AiDiagnostics.record("tool","agent.tool.retry",System.nanoTime()/1_000_000,"纠正重试",error.failure.code)
            }
        }
        error("工具决策未完成")
    }

    private suspend fun decideOnce(context:AgentContext,correction:String?):AgentDecision {
        val prompt=AgentModelPrompts.decision(context,correction)
        val read=AgentModelPrompts.readRefs(context)
        val unread=prompt.evidence.filter { it.ref !in read }.take(LocalToolCodec.MaxRead)
        // 仅提供当前可执行的工具；读过的资料不再列入 read_memories 的枚举范围。
        val tools=buildList {
            add(definition("search_memories","搜索本地记忆；缺少资料时换检索词，source/date可省略",
                """{"query":{"type":"string","maxLength":200},"source":{"type":"string","enum":["photo","text","link","event","journal","chat","contact","web"]},"date":{"type":"string"}}""","\"query\""))
            if(unread.isNotEmpty()) {
                val ids=JSONArray(unread.map { it.ref.id })
                add(definition("read_memories","读取尚未阅读的已知编号，每次1条，更多资料可下一轮读取",
                    """{"ids":{"type":"array","minItems":1,"maxItems":1,"items":{"type":"string","enum":$ids}}}""","\"ids\""))
            }
            add(definition("ask_user","请求用户补充条件","""{"question":{"type":"string"}}""","\"question\""))
            if(prompt.evidence.isNotEmpty()) add(definition("finish","已有足够证据，结束检索并回答","{}",""))
        }
        val result=AiDiagnostics.trace("agent.generate",AiDiagnostics::shape) {
            runtime.generate(prompt.text,tools=tools,outputTokens=256)
        }
        return AiDiagnostics.trace("agent.tool.validate") {
            if(result.calls.size!=1) throw ModelContractException("TOOL_CALL_COUNT")
            val call=result.calls.single()
            if(call.name=="finish" && prompt.evidence.isEmpty()) throw ModelContractException("NO_EVIDENCE")
            if(call.name=="read_memories" && unread.isEmpty()) throw ModelContractException("REPEATED_READ")
            LocalToolCodec.decode(call.name,call.arguments,context.copy(evidence=unread))
        }
    }

    override suspend fun compose(context:AgentContext):AgentAnswer {
        require(context.evidence.isNotEmpty()) { "没有证据，不能编造答案" }
        // 最多一次纠正重试，仍受外层 Agent 总时限约束；不回填来源、不复用未经校验的旧答案。
        for(attempt in 0..1) {
            val prompt=AgentModelPrompts.answer(context,correction=attempt>0)
            val result=AiDiagnostics.trace("agent.generate",AiDiagnostics::shape) {
                runtime.generate(prompt.text,outputTokens=1024)
            }
            try {
                return AiDiagnostics.trace("agent.answer.parse") {
                    if(result.calls.isNotEmpty()) throw ModelContractException("ANSWER_TOOL_CALL")
                    ModelJson.answer(result.text,prompt.citations)
                }
            } catch(error:AiStageException) {
                if(attempt==1 || error.cause !is ModelContractException) throw error
                AiDiagnostics.record("answer","agent.answer.retry",System.nanoTime()/1_000_000,"纠正重试",error.failure.code)
            }
        }
        error("回答未完成")
    }
    private fun definition(name:String,description:String,properties:String,required:String)=tool(object:OpenApiTool {
        override fun getToolDescriptionJsonString()="""{"name":"$name","description":"$description","parameters":{"type":"object","properties":$properties,"required":[$required]}}"""
        override fun execute(paramsJsonString:String):String=error("禁止自动执行工具")
    })
}
