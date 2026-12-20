# DropZone AI 网关

为 App 提供百炼北京的多模态增强，供应商密钥仅存在服务端环境。使用 Python 3.10+ 标准库，无额外运行依赖。配置变量见 [.env.example](.env.example)。

`POST /v1/enhance` 只接受本次用户批准的 `query` 和 `evidence`。每次最多十份资料、五张压缩 JPEG，执行一次 1024 维 `qwen3-vl-embedding` 排序和一次 `qwen3-vl-plus` 阅读与回答，不自动扩展资料或重试。答案来源必须属于输入包。向量和资料只在请求内存中使用，不建立云端图库。

当前入口仅绑定本机 loopback，供模拟器联调。公开部署需在 HTTPS 用户认证入口后运行；供应商密钥不能作为 App 访问凭据。
