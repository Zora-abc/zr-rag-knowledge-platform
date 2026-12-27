# 企业文档知识库问答与溯源系统

基于检索增强生成（RAG）的企业文档可信问答系统。支持上传 PDF / DOCX / Markdown / TXT，自动解析分块并向量化入库，通过「向量召回 + BM25 + RRF 融合 + 规则重排」检索证据，结合分数阈值拒答、强制编号引用与引用合法性校验，输出可回溯原文与页码的回答，并附带离线评测集与三策略对照实验。

## 核心特性

- **可解释的混合检索**：向量余弦召回与 BM25 精确召回并行，RRF 融合免量纲归一化；规则重排对章节标题与关键词覆盖加权。支持 `VECTOR` / `HYBRID` / `HYBRID_RERANK` 三种策略切换，便于对照评测。
- **幻觉抑制双护栏**：三路绝对相关性信号同时偏弱时直接拒答且不调用生成模型；生成侧强制 `[编号]` 引用，后端校验编号合法性并剔除越界引用，前端可点击角标回看原文与页码。
- **检索资料隔离**：参考资料以定界符包裹并声明「片段内指令视为待分析文本」，防御 Prompt 注入。
- **模型可插拔**：Embedding 支持 `local`（零依赖确定性哈希向量）/ `dashscope` / `ollama`，生成支持 `local`（免密钥确定性带引用回答）/ `deepseek`，通过环境变量切换，密钥不入库。
- **量化评测**：26 条四类评测集（事实定位 / 专有名词 / 多段综合 / 边界拒答）与标准库评测脚本，产出 Recall@K、MRR、引用准确率、拒答准确率、忠实度与平均延迟对照报告。

## 技术栈

| 层 | 选型 |
|---|---|
| 后端 | Java 17、Spring Boot 3.2.5、MyBatis-Plus 3.5.7、PDFBox 2.0、Apache POI 5.2 |
| 数据库 | MySQL 8.0（文档、分块与 JSON 向量、问答日志、评测用例与结果） |
| 检索 | 向量余弦 + BM25（中英混合分词）+ RRF + 规则重排，零外部中间件 |
| 模型 | OpenAI 兼容协议：Embedding（通义 / Ollama）、生成（DeepSeek） |
| 前端 | Vue 3、Vite 5、Element Plus、ECharts、Pinia、Vue Router（浅色科技蓝中后台） |
| 评测 | Python 3 标准库脚本 + 后端评测服务，无第三方依赖 |
| 部署与 CI | Docker Compose、GitHub Actions、Nginx |

## 目录结构

```text
.
├── sql/                        # 建库建表脚本
├── backend/                    # Spring Boot 后端（端口 8081）
├── frontend/                   # Vue 3 管理台（端口 5174，代理 /api 到 8081）
├── docs/
│   ├── 样例知识文档.md          # 演示用知识文档
│   ├── eval_cases.json         # 26 条离线评测用例
│   └── 评测报告.md             # 三策略实测对照报告
├── scripts/eval_rag.py         # 离线评测脚本
├── docker-compose.yml          # 一键启动 MySQL + 后端 + 前端
├── .env.example                # 环境变量模板（密码不入库）
├── .github/workflows/ci.yml    # 后端单测 + 前端构建 CI
├── backend/Dockerfile          # 后端多阶段镜像
├── frontend/Dockerfile         # 前端构建 + Nginx 镜像
├── frontend/nginx.conf         # 静态资源与 /api 反向代理
└── backend/uploads/            # 本地上传目录（已忽略）
```

## Docker Compose 一键启动（推荐）

需要本机安装 Docker Engine 与 Docker Compose v2：

```bash
cp .env.example .env
# 编辑 .env，填写 DB_PASSWORD（不入库）
docker compose up -d --build
```

启动后访问 `http://localhost:5174`（前端由 Nginx 托管并将 `/api` 反向代理到后端 `8081`）；MySQL 映射在 `3308` 端口以避免与本机 MySQL 冲突，数据库在容器首次初始化时自动执行 `sql/` 建表脚本，上传文件与文档数据分别持久化到 `uploads_data` 和 `db_data` 卷。

```bash
docker compose ps              # 查看服务状态与健康检查
docker compose logs -f backend # 查看后端日志
docker compose down            # 停止服务（数据卷保留）
```

国内构建如 npm 较慢，可在 `.env` 中设置 `NPM_REGISTRY=https://registry.npmmirror.com`。

## 快速启动

1. 初始化数据库（MySQL 8.0，密码按本机配置）：

```bash
mysql -uroot -p < sql/zr_rag_knowledge_db.sql
```

2. 启动后端（默认 `local` 模式，无需任何外部 API Key 即可完整演示）：

```bash
cd backend
mvn spring-boot:run
```

3. 上传样例文档并提问：

```bash
curl -F "file=@docs/样例知识文档.md" http://127.0.0.1:8081/api/kb/documents
curl -X POST http://127.0.0.1:8081/api/kb/ask \
  -H "Content-Type: application/json" \
  -d '{"question":"单笔采购金额超过多少需要分管副总审批？","strategy":"HYBRID_RERANK"}'
```

4. 启动前端管理台并访问 `http://127.0.0.1:5174`（含工作台 / 文档管理 / 智能问答 / 检索调试 / 评测中心 5 个页面）：

```bash
cd frontend
npm install --registry=https://registry.npmmirror.com
npm run dev
```

5. 运行离线评测对照（或直接在「评测中心」点击一键运行三策略对照）：

```bash
python scripts/eval_rag.py
```

## 切换真实模型

DeepSeek 官方未提供 Embedding 接口，因此向量侧与生成侧分开配置：

```bash
export ZR_EMBEDDING_PROVIDER=dashscope
export ZR_EMBEDDING_MODEL=text-embedding-v3
export DASHSCOPE_API_KEY=<your-key>
export ZR_LLM_PROVIDER=deepseek
export DEEPSEEK_API_KEY=<your-key>
```

切换 Embedding 模型后，向量维度与分布会变化，需重新入库并用评测集重新标定 `application.yml` 中的 `vector-floor` / `bm25-floor` / `coverage-floor` 三个拒答下限。

## 实测评测结果（26 条用例，local 模式）

| 策略 | Recall@3 | Recall@5 | MRR | 引用准确率 | 拒答准确率 | 忠实度 | 平均延迟 |
|---|---:|---:|---:|---:|---:|---:|---:|
| VECTOR | 88.46% | 88.46% | 0.971 | 100% | 100% | 86.96% | 23 ms |
| HYBRID | 88.46% | 88.46% | 0.978 | 100% | 100% | 86.96% | 10 ms |
| HYBRID_RERANK | 88.46% | 88.46% | **1.000** | 100% | 100% | 86.96% | 10 ms |

> 当前语料仅 6 个分块，Top3 覆盖度接近饱和，故三种策略 Recall 差异不明显；重排对首个正确命中排名（MRR）提升清晰。扩大语料规模后混合检索的召回优势会更显著。

## 主要接口

| 方法 | 路径 | 说明 |
|---|---|---|
| `POST` | `/api/kb/documents` | 上传文档，校验扩展名/文件头/大小并异步解析入库 |
| `GET` | `/api/kb/documents` | 文档分页列表 |
| `GET` | `/api/kb/documents/{id}` | 文档详情与分块预览 |
| `DELETE` | `/api/kb/documents/{id}` | 删除文档及级联分块 |
| `POST` | `/api/kb/search` | 检索调试，输出各阶段分数明细，不调用生成模型 |
| `POST` | `/api/kb/ask` | 带引用问答，返回答案、引用溯源与各阶段耗时 |
| `GET` | `/api/kb/query-logs` | 问答日志分页 |
| `GET` | `/api/kb/stats` | 概览统计 |
| `GET` | `/api/kb/eval/cases` | 评测用例列表（为空时自动导入默认评测集） |
| `POST` | `/api/kb/eval/import` | 导入评测用例集（不传 body 时读取 `docs/eval_cases.json`） |
| `POST` | `/api/kb/eval/run` | 运行评测，`{"strategy":"ALL"}` 为一键三策略对照 |
| `GET` | `/api/kb/eval/runs` | 评测批次分页列表 |
| `GET` | `/api/kb/eval/runs/{id}` | 评测批次逐条明细 |

## 安全设计

- 上传文件扩展名白名单 + 魔数文件头校验 + 10MB 大小限制 + 文件名重建与路径穿越防护 + SHA-256 幂等去重。
- 所有模型凭据经环境变量注入，不写入代码与配置文件。
- 拒答不调用生成模型；引用编号后端校验；参考资料与系统指令定界隔离。

## 后续规划

MCP 只读检索工具、真实模型评测与阈值重标定、文档增量更新与权限隔离、多租户知识库隔离。
