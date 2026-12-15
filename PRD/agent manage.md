企业级 Agent 管理平台总体建设方案（V1.0）
产品定位已确定
 正式方案基线


本方案按照你确定的四项产品决策展开，作为产品立项、架构评审、研发任务分解和项目实施的统一基线。
Enterprise Agent Platform
企业级 Agent 构建、编排、运行与运营管理平台
核心定位

混合型平台

业务低代码 + 研发专业扩展

使用人群

业务 + 研发

协同构建和运营 Agent

部署模式

Hybrid

控制平面 + 多种运行环境

构建方式

双模式 Builder

配置式 + 拖拽式工作流



产品核心价值

让业务人员能够自主创建 Agent，让研发人员能够开发和沉淀 Agent 能力，让企业能够统一管理 Agent 的全生命周期。

方案目录
本次方案覆盖六个交付部分：
1. 产品总体方案：产品定位、用户角色、功能架构、产品边界。
2. 详细 PRD：功能需求、业务流程、页面、规则和验收标准。
3. 系统架构：混合部署架构、DSH 集成、服务拆分和安全设计。
4. 数据库 DDL：核心表结构、索引、约束和数据关系。
5. API 接口：核心接口、请求响应、权限和执行事件。
6. 研发任务分解：WBS、人员配置、里程碑、测试和交付标准。
关键架构决策：管理平台和 Agent Runtime 分离。

平台负责 Agent 的定义、配置、编排、版本、权限和运营；DSH 负责执行。Workflow 引擎负责流程调度，业务工具和 MCP 负责连接企业系统。不要让 DSH 同时承担所有管理职能。
第一部分：产品总体方案
1.1 产品定位
产品名称：企业级 Agent 管理与构建平台（Enterprise Agent Platform，简称 EAP）。

产品不是单纯的 Agent 对话平台，也不是 Dify 的简单复刻，而是面向企业业务和研发团队的 Agent 全生命周期管理平台。

产品包含两个构建入口：
- 业务构建模式： 通过配置、模板和可视化工作流创建 Agent。
- 专业开发模式： 通过 SDK、插件、代码、MCP 和自定义 Skill 扩展 Agent。
两种模式共用同一套 Agent Definition、能力注册中心、版本管理、发布系统和 Runtime。
1.2 用户角色与权限设计
角色	主要职责	权限
平台管理员	管理平台和组织	全局管理
租户管理员	管理企业、部门、成员	租户管理
Agent 产品经理	创建业务 Agent	Agent 配置、测试
Agent 开发工程师	开发 Skill、Tool、插件	专业构建、调试
Agent 测试人员	测试、评估 Agent	测试集、评估
Agent 发布管理员	审批及发布	发布、回滚
业务使用者	使用已发布 Agent	调用、反馈
审计人员	查看运行和操作记录	只读审计

权限模型采用 RBAC + 资源级授权。

不能只通过页面菜单控制权限，API、Runtime 和工具执行时都必须再次验证权限。
1.3 产品功能架构
#chatgpt-mermaid-_r_n8_{font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";font-size:16px;fill:rgb(237, 237, 237);}@keyframes edge-animation-frame{from{stroke-dashoffset:0;}}@keyframes dash{to{stroke-dashoffset:0;}}#chatgpt-mermaid-_r_n8_ .edge-animation-slow{stroke-dasharray:9,5!important;stroke-dashoffset:900;animation:dash 50s linear infinite;stroke-linecap:round;}#chatgpt-mermaid-_r_n8_ .edge-animation-fast{stroke-dasharray:9,5!important;stroke-dashoffset:900;animation:dash 20s linear infinite;stroke-linecap:round;}#chatgpt-mermaid-_r_n8_ .error-icon{fill:rgb(48, 48, 48);}#chatgpt-mermaid-_r_n8_ .error-text{fill:rgb(237, 237, 237);stroke:rgb(237, 237, 237);}#chatgpt-mermaid-_r_n8_ .edge-thickness-normal{stroke-width:1px;}#chatgpt-mermaid-_r_n8_ .edge-thickness-thick{stroke-width:3.5px;}#chatgpt-mermaid-_r_n8_ .edge-pattern-solid{stroke-dasharray:0;}#chatgpt-mermaid-_r_n8_ .edge-thickness-invisible{stroke-width:0;fill:none;}#chatgpt-mermaid-_r_n8_ .edge-pattern-dashed{stroke-dasharray:3;}#chatgpt-mermaid-_r_n8_ .edge-pattern-dotted{stroke-dasharray:2;}#chatgpt-mermaid-_r_n8_ .marker{fill:rgb(175, 175, 175);stroke:rgb(175, 175, 175);}#chatgpt-mermaid-_r_n8_ .marker.cross{stroke:rgb(175, 175, 175);}#chatgpt-mermaid-_r_n8_ svg{font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";font-size:16px;}#chatgpt-mermaid-_r_n8_ p{margin:0;}#chatgpt-mermaid-_r_n8_ .label{font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";color:rgb(237, 237, 237);}#chatgpt-mermaid-_r_n8_ .cluster-label text{fill:rgb(237, 237, 237);}#chatgpt-mermaid-_r_n8_ .cluster-label span{color:rgb(237, 237, 237);}#chatgpt-mermaid-_r_n8_ .cluster-label span p{background-color:transparent;}#chatgpt-mermaid-_r_n8_ .label text,#chatgpt-mermaid-_r_n8_ span{fill:rgb(237, 237, 237);color:rgb(237, 237, 237);}#chatgpt-mermaid-_r_n8_ .node rect,#chatgpt-mermaid-_r_n8_ .node circle,#chatgpt-mermaid-_r_n8_ .node ellipse,#chatgpt-mermaid-_r_n8_ .node polygon,#chatgpt-mermaid-_r_n8_ .node path{fill:rgb(9, 23, 44);stroke:rgb(31, 78, 148);stroke-width:1px;}#chatgpt-mermaid-_r_n8_ .rough-node .label text,#chatgpt-mermaid-_r_n8_ .node .label text,#chatgpt-mermaid-_r_n8_ .image-shape .label,#chatgpt-mermaid-_r_n8_ .icon-shape .label{text-anchor:middle;}#chatgpt-mermaid-_r_n8_ .node .katex path{fill:#000;stroke:#000;stroke-width:1px;}#chatgpt-mermaid-_r_n8_ .rough-node .label,#chatgpt-mermaid-_r_n8_ .node .label,#chatgpt-mermaid-_r_n8_ .image-shape .label,#chatgpt-mermaid-_r_n8_ .icon-shape .label{text-align:center;}#chatgpt-mermaid-_r_n8_ .node.clickable{cursor:pointer;}#chatgpt-mermaid-_r_n8_ .root .anchor path{fill:rgb(175, 175, 175)!important;stroke-width:0;stroke:rgb(175, 175, 175);}#chatgpt-mermaid-_r_n8_ .arrowheadPath{fill:rgb(175, 175, 175);}#chatgpt-mermaid-_r_n8_ .edgePath .path{stroke:rgb(175, 175, 175);stroke-width:1px;}#chatgpt-mermaid-_r_n8_ .flowchart-link{stroke:rgb(175, 175, 175);fill:none;}#chatgpt-mermaid-_r_n8_ .edgeLabel{background-color:rgb(0, 0, 0);text-align:center;}#chatgpt-mermaid-_r_n8_ .edgeLabel p{background-color:rgb(0, 0, 0);}#chatgpt-mermaid-_r_n8_ .edgeLabel rect{opacity:0.5;background-color:rgb(0, 0, 0);fill:rgb(0, 0, 0);}#chatgpt-mermaid-_r_n8_ .labelBkg{background-color:rgba(0, 0, 0, 0.5);}#chatgpt-mermaid-_r_n8_ .cluster rect{fill:rgb(48, 48, 48);stroke:rgba(255, 255, 255, 0.15);stroke-width:1px;}#chatgpt-mermaid-_r_n8_ .cluster text{fill:rgb(237, 237, 237);}#chatgpt-mermaid-_r_n8_ .cluster span{color:rgb(237, 237, 237);}#chatgpt-mermaid-_r_n8_ div.mermaidTooltip{position:absolute;text-align:center;max-width:200px;padding:2px;font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";font-size:12px;background:rgb(48, 48, 48);border:1px solid rgba(255, 255, 255, 0.15);border-radius:2px;pointer-events:none;z-index:100;}#chatgpt-mermaid-_r_n8_ .flowchartTitleText{text-anchor:middle;font-size:18px;fill:rgb(237, 237, 237);}#chatgpt-mermaid-_r_n8_ rect.text{fill:none;stroke-width:0;}#chatgpt-mermaid-_r_n8_ .icon-shape,#chatgpt-mermaid-_r_n8_ .image-shape{background-color:rgb(0, 0, 0);text-align:center;}#chatgpt-mermaid-_r_n8_ .icon-shape p,#chatgpt-mermaid-_r_n8_ .image-shape p{background-color:rgb(0, 0, 0);padding:2px;}#chatgpt-mermaid-_r_n8_ .icon-shape .label rect,#chatgpt-mermaid-_r_n8_ .image-shape .label rect{opacity:0.5;background-color:rgb(0, 0, 0);fill:rgb(0, 0, 0);}#chatgpt-mermaid-_r_n8_ .label-icon{display:inline-block;height:1em;overflow:visible;vertical-align:-0.125em;}#chatgpt-mermaid-_r_n8_ .node .label-icon path{fill:currentColor;stroke:revert;stroke-width:revert;}#chatgpt-mermaid-_r_n8_ .node .neo-node{stroke:rgb(31, 78, 148);}#chatgpt-mermaid-_r_n8_ [data-look="neo"].node rect,#chatgpt-mermaid-_r_n8_ [data-look="neo"].cluster rect,#chatgpt-mermaid-_r_n8_ [data-look="neo"].node polygon{stroke:url(#chatgpt-mermaid-_r_n8_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_n8_ [data-look="neo"].swimlane.cluster rect{filter:none;}#chatgpt-mermaid-_r_n8_ [data-look="neo"].node path{stroke:url(#chatgpt-mermaid-_r_n8_-gradient);stroke-width:1px;}#chatgpt-mermaid-_r_n8_ [data-look="neo"].node .outer-path{filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_n8_ [data-look="neo"].node .neo-line path{stroke:rgb(31, 78, 148);filter:none;}#chatgpt-mermaid-_r_n8_ [data-look="neo"].node circle{stroke:url(#chatgpt-mermaid-_r_n8_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_n8_ [data-look="neo"].node circle .state-start{fill:#000000;}#chatgpt-mermaid-_r_n8_ [data-look="neo"].icon-shape .icon{fill:url(#chatgpt-mermaid-_r_n8_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_n8_ [data-look="neo"].icon-shape .icon-neo path{stroke:url(#chatgpt-mermaid-_r_n8_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_n8_ .node text{font-size:14px;font-weight:600;letter-spacing:normal;fill:rgb(153, 206, 255);}#chatgpt-mermaid-_r_n8_ .edgeLabels text{font-size:13px;font-weight:600;letter-spacing:-0.08px;fill:rgb(153, 206, 255);}#chatgpt-mermaid-_r_n8_ .node tspan[font-weight="normal"],#chatgpt-mermaid-_r_n8_ .edgeLabels tspan[font-weight="normal"]{font-weight:600;}#chatgpt-mermaid-_r_n8_ .edgeLabel .label rect{opacity:1;rx:13px;ry:13px;fill:rgb(0, 14, 26);stroke:rgb(26, 62, 95);stroke-width:1px;}#chatgpt-mermaid-_r_n8_ .node rect,#chatgpt-mermaid-_r_n8_ .node circle,#chatgpt-mermaid-_r_n8_ .node ellipse,#chatgpt-mermaid-_r_n8_ .node polygon,#chatgpt-mermaid-_r_n8_ .node path{fill:rgb(0, 40, 77);stroke:rgba(255, 255, 255, 0.1);stroke-width:1px;}#chatgpt-mermaid-_r_n8_ .node rect{rx:16px;ry:16px;}#chatgpt-mermaid-_r_n8_ .mermaid-decision .label-container{fill:rgb(0, 14, 26);stroke:rgb(26, 62, 95);stroke-dasharray:2,2;}#chatgpt-mermaid-_r_n8_ .edgePaths .flowchart-link{stroke:rgb(175, 175, 175);stroke-width:1px;stroke-linecap:round;stroke-linejoin:round;}#chatgpt-mermaid-_r_n8_ .marker{fill:rgb(175, 175, 175);stroke:rgb(175, 175, 175);}#chatgpt-mermaid-_r_n8_ :root{--mermaid-font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";}企业 Agent 管理平台Agent 工作台Agent 构建中心能力资产中心Agent 发布中心Agent 运营中心平台治理中心Agent 列表Agent 模板Agent 对话配置式 BuilderWorkflow Builder专业开发 SDKSkill RegistryTool RegistryMCP RegistryKnowledge RegistryModel Registry版本管理测试验证审批发布灰度与回滚运行监控质量评估Token 成本用户反馈组织权限安全策略审计日志运行环境





1.4 两种 Agent 构建模式
这是本项目最重要的产品设计。
模式 A：配置式 Builder
业务人员使用









truefoundry.com


通过表单和组件配置 Agent：
- 选择 Agent 模板。
- 配置模型和 Prompt。
- 选择 Skill、MCP 和知识库。
- 设置执行规则。
- 在线测试和发布。


模式 B：可视化 Workflow Builder
业务与研发共同使用









asicreate.io


通过拖拽节点构建复杂业务流程：
- 开始、结束节点。
- LLM 节点。
- Agent 节点。
- Skill / Tool 节点。
- MCP 节点。
- 条件分支、循环。
- 人工审批节点。
- 子流程调用。


模式 C：专业开发模式
研发扩展

- TypeScript / Python SDK。
- 自定义 DSH Plugin。
- 自定义 Skill。
- 自定义工具及 MCP Server。
- 自定义 Workflow 节点。
- 自动化测试和 CI/CD。


三种入口最终统一输出 Agent Definition 和 Workflow Definition。

关键原则：配置式 Builder 和 Workflow Builder 不是两套 Agent 系统，而是两种构建同一个 Agent 资产的方式。
1.5 Hybrid 部署模式设计
Hybrid 不是简单地把平台放在云上、Runtime 放在本地，而是明确区分控制平面与数据执行平面。
#chatgpt-mermaid-_r_n9_{font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";font-size:16px;fill:rgb(237, 237, 237);}@keyframes edge-animation-frame{from{stroke-dashoffset:0;}}@keyframes dash{to{stroke-dashoffset:0;}}#chatgpt-mermaid-_r_n9_ .edge-animation-slow{stroke-dasharray:9,5!important;stroke-dashoffset:900;animation:dash 50s linear infinite;stroke-linecap:round;}#chatgpt-mermaid-_r_n9_ .edge-animation-fast{stroke-dasharray:9,5!important;stroke-dashoffset:900;animation:dash 20s linear infinite;stroke-linecap:round;}#chatgpt-mermaid-_r_n9_ .error-icon{fill:rgb(48, 48, 48);}#chatgpt-mermaid-_r_n9_ .error-text{fill:rgb(237, 237, 237);stroke:rgb(237, 237, 237);}#chatgpt-mermaid-_r_n9_ .edge-thickness-normal{stroke-width:1px;}#chatgpt-mermaid-_r_n9_ .edge-thickness-thick{stroke-width:3.5px;}#chatgpt-mermaid-_r_n9_ .edge-pattern-solid{stroke-dasharray:0;}#chatgpt-mermaid-_r_n9_ .edge-thickness-invisible{stroke-width:0;fill:none;}#chatgpt-mermaid-_r_n9_ .edge-pattern-dashed{stroke-dasharray:3;}#chatgpt-mermaid-_r_n9_ .edge-pattern-dotted{stroke-dasharray:2;}#chatgpt-mermaid-_r_n9_ .marker{fill:rgb(175, 175, 175);stroke:rgb(175, 175, 175);}#chatgpt-mermaid-_r_n9_ .marker.cross{stroke:rgb(175, 175, 175);}#chatgpt-mermaid-_r_n9_ svg{font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";font-size:16px;}#chatgpt-mermaid-_r_n9_ p{margin:0;}#chatgpt-mermaid-_r_n9_ .label{font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";color:rgb(237, 237, 237);}#chatgpt-mermaid-_r_n9_ .cluster-label text{fill:rgb(237, 237, 237);}#chatgpt-mermaid-_r_n9_ .cluster-label span{color:rgb(237, 237, 237);}#chatgpt-mermaid-_r_n9_ .cluster-label span p{background-color:transparent;}#chatgpt-mermaid-_r_n9_ .label text,#chatgpt-mermaid-_r_n9_ span{fill:rgb(237, 237, 237);color:rgb(237, 237, 237);}#chatgpt-mermaid-_r_n9_ .node rect,#chatgpt-mermaid-_r_n9_ .node circle,#chatgpt-mermaid-_r_n9_ .node ellipse,#chatgpt-mermaid-_r_n9_ .node polygon,#chatgpt-mermaid-_r_n9_ .node path{fill:rgb(9, 23, 44);stroke:rgb(31, 78, 148);stroke-width:1px;}#chatgpt-mermaid-_r_n9_ .rough-node .label text,#chatgpt-mermaid-_r_n9_ .node .label text,#chatgpt-mermaid-_r_n9_ .image-shape .label,#chatgpt-mermaid-_r_n9_ .icon-shape .label{text-anchor:middle;}#chatgpt-mermaid-_r_n9_ .node .katex path{fill:#000;stroke:#000;stroke-width:1px;}#chatgpt-mermaid-_r_n9_ .rough-node .label,#chatgpt-mermaid-_r_n9_ .node .label,#chatgpt-mermaid-_r_n9_ .image-shape .label,#chatgpt-mermaid-_r_n9_ .icon-shape .label{text-align:center;}#chatgpt-mermaid-_r_n9_ .node.clickable{cursor:pointer;}#chatgpt-mermaid-_r_n9_ .root .anchor path{fill:rgb(175, 175, 175)!important;stroke-width:0;stroke:rgb(175, 175, 175);}#chatgpt-mermaid-_r_n9_ .arrowheadPath{fill:rgb(175, 175, 175);}#chatgpt-mermaid-_r_n9_ .edgePath .path{stroke:rgb(175, 175, 175);stroke-width:1px;}#chatgpt-mermaid-_r_n9_ .flowchart-link{stroke:rgb(175, 175, 175);fill:none;}#chatgpt-mermaid-_r_n9_ .edgeLabel{background-color:rgb(0, 0, 0);text-align:center;}#chatgpt-mermaid-_r_n9_ .edgeLabel p{background-color:rgb(0, 0, 0);}#chatgpt-mermaid-_r_n9_ .edgeLabel rect{opacity:0.5;background-color:rgb(0, 0, 0);fill:rgb(0, 0, 0);}#chatgpt-mermaid-_r_n9_ .labelBkg{background-color:rgba(0, 0, 0, 0.5);}#chatgpt-mermaid-_r_n9_ .cluster rect{fill:rgb(48, 48, 48);stroke:rgba(255, 255, 255, 0.15);stroke-width:1px;}#chatgpt-mermaid-_r_n9_ .cluster text{fill:rgb(237, 237, 237);}#chatgpt-mermaid-_r_n9_ .cluster span{color:rgb(237, 237, 237);}#chatgpt-mermaid-_r_n9_ div.mermaidTooltip{position:absolute;text-align:center;max-width:200px;padding:2px;font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";font-size:12px;background:rgb(48, 48, 48);border:1px solid rgba(255, 255, 255, 0.15);border-radius:2px;pointer-events:none;z-index:100;}#chatgpt-mermaid-_r_n9_ .flowchartTitleText{text-anchor:middle;font-size:18px;fill:rgb(237, 237, 237);}#chatgpt-mermaid-_r_n9_ rect.text{fill:none;stroke-width:0;}#chatgpt-mermaid-_r_n9_ .icon-shape,#chatgpt-mermaid-_r_n9_ .image-shape{background-color:rgb(0, 0, 0);text-align:center;}#chatgpt-mermaid-_r_n9_ .icon-shape p,#chatgpt-mermaid-_r_n9_ .image-shape p{background-color:rgb(0, 0, 0);padding:2px;}#chatgpt-mermaid-_r_n9_ .icon-shape .label rect,#chatgpt-mermaid-_r_n9_ .image-shape .label rect{opacity:0.5;background-color:rgb(0, 0, 0);fill:rgb(0, 0, 0);}#chatgpt-mermaid-_r_n9_ .label-icon{display:inline-block;height:1em;overflow:visible;vertical-align:-0.125em;}#chatgpt-mermaid-_r_n9_ .node .label-icon path{fill:currentColor;stroke:revert;stroke-width:revert;}#chatgpt-mermaid-_r_n9_ .node .neo-node{stroke:rgb(31, 78, 148);}#chatgpt-mermaid-_r_n9_ [data-look="neo"].node rect,#chatgpt-mermaid-_r_n9_ [data-look="neo"].cluster rect,#chatgpt-mermaid-_r_n9_ [data-look="neo"].node polygon{stroke:url(#chatgpt-mermaid-_r_n9_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_n9_ [data-look="neo"].swimlane.cluster rect{filter:none;}#chatgpt-mermaid-_r_n9_ [data-look="neo"].node path{stroke:url(#chatgpt-mermaid-_r_n9_-gradient);stroke-width:1px;}#chatgpt-mermaid-_r_n9_ [data-look="neo"].node .outer-path{filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_n9_ [data-look="neo"].node .neo-line path{stroke:rgb(31, 78, 148);filter:none;}#chatgpt-mermaid-_r_n9_ [data-look="neo"].node circle{stroke:url(#chatgpt-mermaid-_r_n9_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_n9_ [data-look="neo"].node circle .state-start{fill:#000000;}#chatgpt-mermaid-_r_n9_ [data-look="neo"].icon-shape .icon{fill:url(#chatgpt-mermaid-_r_n9_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_n9_ [data-look="neo"].icon-shape .icon-neo path{stroke:url(#chatgpt-mermaid-_r_n9_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_n9_ .node text{font-size:14px;font-weight:600;letter-spacing:normal;fill:rgb(153, 206, 255);}#chatgpt-mermaid-_r_n9_ .edgeLabels text{font-size:13px;font-weight:600;letter-spacing:-0.08px;fill:rgb(153, 206, 255);}#chatgpt-mermaid-_r_n9_ .node tspan[font-weight="normal"],#chatgpt-mermaid-_r_n9_ .edgeLabels tspan[font-weight="normal"]{font-weight:600;}#chatgpt-mermaid-_r_n9_ .edgeLabel .label rect{opacity:1;rx:13px;ry:13px;fill:rgb(0, 14, 26);stroke:rgb(26, 62, 95);stroke-width:1px;}#chatgpt-mermaid-_r_n9_ .node rect,#chatgpt-mermaid-_r_n9_ .node circle,#chatgpt-mermaid-_r_n9_ .node ellipse,#chatgpt-mermaid-_r_n9_ .node polygon,#chatgpt-mermaid-_r_n9_ .node path{fill:rgb(0, 40, 77);stroke:rgba(255, 255, 255, 0.1);stroke-width:1px;}#chatgpt-mermaid-_r_n9_ .node rect{rx:16px;ry:16px;}#chatgpt-mermaid-_r_n9_ .mermaid-decision .label-container{fill:rgb(0, 14, 26);stroke:rgb(26, 62, 95);stroke-dasharray:2,2;}#chatgpt-mermaid-_r_n9_ .edgePaths .flowchart-link{stroke:rgb(175, 175, 175);stroke-width:1px;stroke-linecap:round;stroke-linejoin:round;}#chatgpt-mermaid-_r_n9_ .marker{fill:rgb(175, 175, 175);stroke:rgb(175, 175, 175);}#chatgpt-mermaid-_r_n9_ :root{--mermaid-font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";}Private Runtime：企业私有执行环境Cloud Runtime：云端执行环境Control Plane：企业统一管理控制面DSH WorkerPrivate MCPPrivate Knowledge Base业务数据库 / APIDSH WorkerWorkflow EngineAgent 管理平台用户 / 租户 / 权限Agent / Skill / ModelRegistry版本 / 发布 / 审批运营 / 审计 / 评估加密控制通道加密控制通道





建议首期部署三个环境：
环境	部署位置	用途
开发环境	云端或研发环境	Agent 开发调试
测试环境	云端 + 私有环境	集成测试、业务验证
生产环境	云端或客户私有环境	正式运行

控制平面与 Runtime 之间采用主动建立的 mTLS 加密连接，避免在企业内网暴露公网可访问的管理端口。

需要区分两种数据：
- 控制数据：Agent 定义、版本号、发布状态、执行任务状态。
- 业务数据：设备日志、用户数据、企业知识库、工具调用结果。
对于私有部署环境，业务数据、完整 Prompt、模型上下文和工具参数原则上留在企业数据平面。控制平面只接收经过授权的必要元数据和脱敏运营指标。

第二部分：详细 PRD
2.1 产品模块需求总表
一级模块	二级功能	优先级	首期
用户中心	用户、组织、角色、权限	P0	是
Agent 工作台	创建、复制、查询、停用	P0	是
Agent Builder	配置式构建	P0	是
Workflow Builder	节点画布、流程执行	P1	基础版
专业开发中心	SDK、插件注册	P1	基础版
模型中心	模型注册、配置、测试	P0	是
Skill 中心	Skill 注册、版本、测试	P0	是
Tool/MCP 中心	工具注册、鉴权、授权	P0	是
知识库中心	文档导入、检索、授权	P1	是
测试中心	对话测试、测试集	P0	是
发布中心	版本、审批、回滚	P0	是
运营中心	执行记录、日志、成本	P1	是
环境中心	云端、私有环境接入	P1	基础版
评估中心	准确率、质量评估	P2	后续完善

2.2 Agent 工作台 PRD
页面目标： 管理企业所有 Agent 资产。

主要页面字段：
字段	类型	规则
Agent 名称	文本	必填，同租户唯一
Agent ID	系统生成	全局唯一
Agent 类型	下拉	Chat / Workflow / Multi-Agent
所属业务	下拉	关联业务组织
Agent 描述	文本	必填
创建人	系统字段	自动记录
当前版本	系统字段	自动关联
部署环境	多选	Dev / Test / Prod
状态	系统字段	Draft / Published / Disabled

操作功能：
- 新建 Agent。
- 编辑 Agent。
- 复制 Agent。
- 删除草稿。
- 停用已发布 Agent。
- 查看版本历史。
- 查看运行记录。
- 查看关联 Skill 和 Workflow。
业务规则：
1. 已发布版本不允许直接修改。
2. 修改已发布 Agent 必须生成新版本。
3. 删除已发布 Agent 必须先停用，并检查是否仍有生产调用。
4. Agent 复制时，默认引用原有能力版本，不复制凭据。
5. 每次执行必须绑定明确的 Agent 版本。
验收标准：
- 可以完成 Agent 创建、修改、复制。
- 不同租户无法查询其他租户 Agent。
- Agent 版本和发布记录可以追溯。
- 停用 Agent 后新任务不能启动，已运行任务按照配置完成或安全中止。
2.3 Agent Builder PRD
建议采用六步式构建流程。
步骤	页面功能	必须完成的校验
1	基础信息	名称、类型、描述
2	模型配置	模型可用性、密钥有效性
3	Prompt 配置	Prompt 完整性
4	能力绑定	Skill、Tool 权限
5	知识库绑定	检索权限、知识库状态
6	执行策略	超时、轮次、审批策略

核心业务规则：
- Agent 必须绑定至少一个可用模型。
- 工具必须通过权限校验后才能绑定。
- 业务使用者不能自行绑定未经审批的生产 Tool。
- 模型密钥必须引用凭据中心，不允许写入配置 JSON。
- Agent Definition 采用 Schema 版本管理。
- 保存草稿不触发生产部署。
- 发布前必须通过配置校验和测试门禁。
2.4 Workflow Builder PRD
首期支持以下节点：
节点	输入	输出	说明
Start	用户输入	流程上下文	流程入口
LLM	Prompt、上下文	文本/结构化结果	模型推理
Agent	Agent ID、任务	Agent 结果	调用子 Agent
Skill	Skill 参数	Skill 输出	执行标准能力
Tool	Tool 参数	Tool 结果	调用业务接口
MCP	工具参数	MCP 返回值	外部工具调用
Condition	判断表达式	分支结果	条件判断
Loop	集合、循环限制	迭代结果	循环
Human Approval	审批请求	通过/拒绝	人工介入
End	流程结果	最终输出	流程结束









blog.n8n.io


流程设计规则：
1. 每个节点必须有唯一 Node ID。
2. 节点输入和输出必须有 Schema。
3. 禁止无限循环。
4. 所有节点需要配置超时策略。
5. 失败节点支持重试或进入异常分支。
6. 流程必须支持运行轨迹追踪。
7. Workflow 发布后生成不可变版本。
8. 人工审批节点必须记录审批人和审批结果。
建议 V1 先支持有向无环主流程及受限循环，不要首期实现任意复杂的并行图执行。
2.5 Skill 中心 PRD
Skill 生命周期：

Draft → Testing → Published → Deprecated

Skill 配置包含：
- Skill ID。
- 名称及描述。
- 业务分类。
- 输入 JSON Schema。
- 输出 JSON Schema。
- 执行实现类型。
- 依赖 Tool / MCP。
- 权限范围。
- 版本号。
- 测试用例。
需要区分：
类型	管理方式
指令型 Skill	Prompt / Markdown 规范
工具型 Skill	调用 Tool 或 MCP
流程型 Skill	调用 Workflow
代码型 Skill	由研发提交、审核和发布代码包

平台不应把任意上传的脚本直接执行。代码型 Skill 必须通过签名、扫描、依赖检查和沙箱验证。
2.6 模型中心 PRD
功能：
- 模型供应商注册。
- 模型 API 配置。
- 模型连通性测试。
- 模型能力标签。
- 模型路由策略。
- 模型成本配置。
- 模型上下线。
建议模型统一抽象：
{
  "provider": "deepseek",
  "model": "deepseek-chat",
  "endpoint_ref": "credential_001",
  "capabilities": [
    "chat",
    "tool_call"
  ],
  "enabled": true
}


模型供应商和模型名称不应写死在前端。要支持 DeepSeek、其他兼容 OpenAI API 的模型以及后续本地部署模型。
2.7 测试与评估 PRD
分为三个测试层次：
测试类型	测试内容	验收结果
配置测试	Prompt、模型、工具配置	配置是否合法
功能测试	真实业务输入和输出	是否正确完成任务
质量评估	准确性、稳定性、成本	是否达到发布门槛

测试指标建议：
- 任务成功率。
- 答案正确率。
- 工具调用成功率。
- 知识检索命中率。
- 平均执行时间。
- Token 消耗。
- 人工介入率。
评估规则要支持按 Agent 类型配置，不能所有 Agent 都采用同一套准确率标准。
2.8 发布管理 PRD
版本状态：
Draft
  ↓
Testing
  ↓
Pending Approval
  ↓
Approved
  ↓
Deploying
  ↓
Published
  ↓
Deprecated


发布策略：
- 开发环境：开发人员自主发布。
- 测试环境：测试人员验证。
- 生产环境：发布管理员审批。
- 生产发布：支持灰度。
- 运行异常：可切换到上一个已验证版本。
回滚必须是部署版本切换，不能通过修改原有历史版本实现。
2.9 运营监控 PRD
运营看板应至少包括：
指标	计算方式
Agent 调用量	成功 + 失败的任务数
任务成功率	成功任务数 / 总任务数
平均响应时间	总执行时长 / 任务数
工具调用成功率	成功调用数 / 总调用数
Token 消耗	输入 Token + 输出 Token
单次任务成本	该任务各模型及工具成本汇总
用户满意度	用户评价统计

提供四个下钻维度：
- 按 Agent。
- 按 Agent 版本。
- 按业务部门。
- 按 Runtime 部署环境。
私有运行环境可以只上报脱敏统计数据，原始业务内容保留在本地。

第三部分：系统技术架构
3.1 技术选型
层级	推荐方案	说明
前端	React + TypeScript	管理工作台
UI	Ant Design	企业级组件
Workflow	React Flow	流程画布
后端	NestJS	管理服务
Agent Runtime	DSH SDK	Agent 执行
Workflow Runtime	DSH Workflow 能力优先评估	流程执行
数据库	PostgreSQL	业务元数据
缓存	Redis	任务状态、缓存
消息队列	RabbitMQ / Redis Streams	异步任务
对象存储	S3 / MinIO	文件和文档
向量检索	pgvector	首期知识库
认证	OIDC / 企业 IAM	身份认证
监控	OpenTelemetry	链路追踪
部署	Docker + Kubernetes	云和私有环境

一个需要特别纠正的技术边界：DSH 不只是一个简单的 Agent Loop。其当前仓库已经包含 Skill、MCP、Workflow、Subagent、Jobs、Session 等能力族。应先做能力复用盘点，避免自己再造一套重复的执行引擎。
GitHub+1

3.2 DSH 接入实施策略
DSH 官方 SDK 目前的运行方式是：SDK Client 启动一个指定 Profile 的 DSH Runtime 子进程，通过 stdio 上的 NDJSON JSON-RPC 通信，支持会话、Prompt 和运行事件。
GitHub+1


因此首期建议架构如下：
#chatgpt-mermaid-_r_nj_{font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";font-size:16px;fill:rgb(237, 237, 237);}@keyframes edge-animation-frame{from{stroke-dashoffset:0;}}@keyframes dash{to{stroke-dashoffset:0;}}#chatgpt-mermaid-_r_nj_ .edge-animation-slow{stroke-dasharray:9,5!important;stroke-dashoffset:900;animation:dash 50s linear infinite;stroke-linecap:round;}#chatgpt-mermaid-_r_nj_ .edge-animation-fast{stroke-dasharray:9,5!important;stroke-dashoffset:900;animation:dash 20s linear infinite;stroke-linecap:round;}#chatgpt-mermaid-_r_nj_ .error-icon{fill:rgb(48, 48, 48);}#chatgpt-mermaid-_r_nj_ .error-text{fill:rgb(237, 237, 237);stroke:rgb(237, 237, 237);}#chatgpt-mermaid-_r_nj_ .edge-thickness-normal{stroke-width:1px;}#chatgpt-mermaid-_r_nj_ .edge-thickness-thick{stroke-width:3.5px;}#chatgpt-mermaid-_r_nj_ .edge-pattern-solid{stroke-dasharray:0;}#chatgpt-mermaid-_r_nj_ .edge-thickness-invisible{stroke-width:0;fill:none;}#chatgpt-mermaid-_r_nj_ .edge-pattern-dashed{stroke-dasharray:3;}#chatgpt-mermaid-_r_nj_ .edge-pattern-dotted{stroke-dasharray:2;}#chatgpt-mermaid-_r_nj_ .marker{fill:rgb(175, 175, 175);stroke:rgb(175, 175, 175);}#chatgpt-mermaid-_r_nj_ .marker.cross{stroke:rgb(175, 175, 175);}#chatgpt-mermaid-_r_nj_ svg{font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";font-size:16px;}#chatgpt-mermaid-_r_nj_ p{margin:0;}#chatgpt-mermaid-_r_nj_ .label{font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";color:rgb(237, 237, 237);}#chatgpt-mermaid-_r_nj_ .cluster-label text{fill:rgb(237, 237, 237);}#chatgpt-mermaid-_r_nj_ .cluster-label span{color:rgb(237, 237, 237);}#chatgpt-mermaid-_r_nj_ .cluster-label span p{background-color:transparent;}#chatgpt-mermaid-_r_nj_ .label text,#chatgpt-mermaid-_r_nj_ span{fill:rgb(237, 237, 237);color:rgb(237, 237, 237);}#chatgpt-mermaid-_r_nj_ .node rect,#chatgpt-mermaid-_r_nj_ .node circle,#chatgpt-mermaid-_r_nj_ .node ellipse,#chatgpt-mermaid-_r_nj_ .node polygon,#chatgpt-mermaid-_r_nj_ .node path{fill:rgb(9, 23, 44);stroke:rgb(31, 78, 148);stroke-width:1px;}#chatgpt-mermaid-_r_nj_ .rough-node .label text,#chatgpt-mermaid-_r_nj_ .node .label text,#chatgpt-mermaid-_r_nj_ .image-shape .label,#chatgpt-mermaid-_r_nj_ .icon-shape .label{text-anchor:middle;}#chatgpt-mermaid-_r_nj_ .node .katex path{fill:#000;stroke:#000;stroke-width:1px;}#chatgpt-mermaid-_r_nj_ .rough-node .label,#chatgpt-mermaid-_r_nj_ .node .label,#chatgpt-mermaid-_r_nj_ .image-shape .label,#chatgpt-mermaid-_r_nj_ .icon-shape .label{text-align:center;}#chatgpt-mermaid-_r_nj_ .node.clickable{cursor:pointer;}#chatgpt-mermaid-_r_nj_ .root .anchor path{fill:rgb(175, 175, 175)!important;stroke-width:0;stroke:rgb(175, 175, 175);}#chatgpt-mermaid-_r_nj_ .arrowheadPath{fill:rgb(175, 175, 175);}#chatgpt-mermaid-_r_nj_ .edgePath .path{stroke:rgb(175, 175, 175);stroke-width:1px;}#chatgpt-mermaid-_r_nj_ .flowchart-link{stroke:rgb(175, 175, 175);fill:none;}#chatgpt-mermaid-_r_nj_ .edgeLabel{background-color:rgb(0, 0, 0);text-align:center;}#chatgpt-mermaid-_r_nj_ .edgeLabel p{background-color:rgb(0, 0, 0);}#chatgpt-mermaid-_r_nj_ .edgeLabel rect{opacity:0.5;background-color:rgb(0, 0, 0);fill:rgb(0, 0, 0);}#chatgpt-mermaid-_r_nj_ .labelBkg{background-color:rgba(0, 0, 0, 0.5);}#chatgpt-mermaid-_r_nj_ .cluster rect{fill:rgb(48, 48, 48);stroke:rgba(255, 255, 255, 0.15);stroke-width:1px;}#chatgpt-mermaid-_r_nj_ .cluster text{fill:rgb(237, 237, 237);}#chatgpt-mermaid-_r_nj_ .cluster span{color:rgb(237, 237, 237);}#chatgpt-mermaid-_r_nj_ div.mermaidTooltip{position:absolute;text-align:center;max-width:200px;padding:2px;font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";font-size:12px;background:rgb(48, 48, 48);border:1px solid rgba(255, 255, 255, 0.15);border-radius:2px;pointer-events:none;z-index:100;}#chatgpt-mermaid-_r_nj_ .flowchartTitleText{text-anchor:middle;font-size:18px;fill:rgb(237, 237, 237);}#chatgpt-mermaid-_r_nj_ rect.text{fill:none;stroke-width:0;}#chatgpt-mermaid-_r_nj_ .icon-shape,#chatgpt-mermaid-_r_nj_ .image-shape{background-color:rgb(0, 0, 0);text-align:center;}#chatgpt-mermaid-_r_nj_ .icon-shape p,#chatgpt-mermaid-_r_nj_ .image-shape p{background-color:rgb(0, 0, 0);padding:2px;}#chatgpt-mermaid-_r_nj_ .icon-shape .label rect,#chatgpt-mermaid-_r_nj_ .image-shape .label rect{opacity:0.5;background-color:rgb(0, 0, 0);fill:rgb(0, 0, 0);}#chatgpt-mermaid-_r_nj_ .label-icon{display:inline-block;height:1em;overflow:visible;vertical-align:-0.125em;}#chatgpt-mermaid-_r_nj_ .node .label-icon path{fill:currentColor;stroke:revert;stroke-width:revert;}#chatgpt-mermaid-_r_nj_ .node .neo-node{stroke:rgb(31, 78, 148);}#chatgpt-mermaid-_r_nj_ [data-look="neo"].node rect,#chatgpt-mermaid-_r_nj_ [data-look="neo"].cluster rect,#chatgpt-mermaid-_r_nj_ [data-look="neo"].node polygon{stroke:url(#chatgpt-mermaid-_r_nj_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_nj_ [data-look="neo"].swimlane.cluster rect{filter:none;}#chatgpt-mermaid-_r_nj_ [data-look="neo"].node path{stroke:url(#chatgpt-mermaid-_r_nj_-gradient);stroke-width:1px;}#chatgpt-mermaid-_r_nj_ [data-look="neo"].node .outer-path{filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_nj_ [data-look="neo"].node .neo-line path{stroke:rgb(31, 78, 148);filter:none;}#chatgpt-mermaid-_r_nj_ [data-look="neo"].node circle{stroke:url(#chatgpt-mermaid-_r_nj_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_nj_ [data-look="neo"].node circle .state-start{fill:#000000;}#chatgpt-mermaid-_r_nj_ [data-look="neo"].icon-shape .icon{fill:url(#chatgpt-mermaid-_r_nj_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_nj_ [data-look="neo"].icon-shape .icon-neo path{stroke:url(#chatgpt-mermaid-_r_nj_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_nj_ .node text{font-size:14px;font-weight:600;letter-spacing:normal;fill:rgb(153, 206, 255);}#chatgpt-mermaid-_r_nj_ .edgeLabels text{font-size:13px;font-weight:600;letter-spacing:-0.08px;fill:rgb(153, 206, 255);}#chatgpt-mermaid-_r_nj_ .node tspan[font-weight="normal"],#chatgpt-mermaid-_r_nj_ .edgeLabels tspan[font-weight="normal"]{font-weight:600;}#chatgpt-mermaid-_r_nj_ .edgeLabel .label rect{opacity:1;rx:13px;ry:13px;fill:rgb(0, 14, 26);stroke:rgb(26, 62, 95);stroke-width:1px;}#chatgpt-mermaid-_r_nj_ .node rect,#chatgpt-mermaid-_r_nj_ .node circle,#chatgpt-mermaid-_r_nj_ .node ellipse,#chatgpt-mermaid-_r_nj_ .node polygon,#chatgpt-mermaid-_r_nj_ .node path{fill:rgb(0, 40, 77);stroke:rgba(255, 255, 255, 0.1);stroke-width:1px;}#chatgpt-mermaid-_r_nj_ .node rect{rx:16px;ry:16px;}#chatgpt-mermaid-_r_nj_ .mermaid-decision .label-container{fill:rgb(0, 14, 26);stroke:rgb(26, 62, 95);stroke-dasharray:2,2;}#chatgpt-mermaid-_r_nj_ .edgePaths .flowchart-link{stroke:rgb(175, 175, 175);stroke-width:1px;stroke-linecap:round;stroke-linejoin:round;}#chatgpt-mermaid-_r_nj_ .marker{fill:rgb(175, 175, 175);stroke:rgb(175, 175, 175);}#chatgpt-mermaid-_r_nj_ :root{--mermaid-font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";}Agent Platform APIRuntime SchedulerRuntime AdapterDSH SDK ClientDSH Runtime ProcessModelSkill / MCP / ToolSession EventsEvent CollectorPostgreSQL / Observability





必须验证的关键问题：

DSH SDK 当前公开的核心协议不是前面业务 API 示例中的 createRuntime、loadAgent、execute 这些方法。它们应该是我们自己的 Adapter 接口。实际底层协议应以对应 SDK 版本的协议定义为准。
GitHub+1


建议 Runtime Adapter 做以下封装：
自研接口	底层职责
provision	选择 Profile、Patch、Runtime 配置
initialize	启动 SDK Client 并初始化
openSession	建立 DSH Session
prompt	向指定 Session 发送任务
streamEvents	消费 DSH 事件通知
interrupt	验证并封装实际中断能力
shutdown	关闭 Runtime 和回收资源

中断、恢复和动态加载能力需要按所固定的 DSH 版本逐项验证，不应在技术设计阶段假设一定支持。
3.3 Runtime 资源隔离策略
建议采用三级隔离：
隔离级别	实施方式	场景
租户隔离	不同租户独立授权、数据空间	多企业
Agent 隔离	独立配置、能力白名单、版本	不同 Agent
Runtime 隔离	Worker 进程、容器、网络及资源隔离	高风险业务

对于企业私有部署，建议一个企业部署一个 Runtime Worker 集群，避免不同企业之间共享底层运行环境。
3.4 DSH 版本与扩展管理
建议：
- 固定 DSH 版本及依赖锁文件。
- 将自研插件作为独立 Bundle 管理。
- 不直接修改 DSH 核心代码。
- 维护 DSH Adapter 兼容性测试。
- 维护升级和回滚手册。
- 每个 Agent 发布版本记录对应 Runtime 版本。
DSH 官方明确提示公共 API 处于 pre-stable 状态，升级时需要同步更新消费者。因此不能把 DSH 内部 API 当作长期不变的企业平台接口。
GitHub+1


第四部分：数据库设计及 DDL
4.1 数据模型设计原则
数据库设计采用「业务元数据 + 版本快照 + 运行数据 + 审计数据」四个数据域。
#chatgpt-mermaid-_r_nk_{font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";font-size:16px;fill:rgb(237, 237, 237);}@keyframes edge-animation-frame{from{stroke-dashoffset:0;}}@keyframes dash{to{stroke-dashoffset:0;}}#chatgpt-mermaid-_r_nk_ .edge-animation-slow{stroke-dasharray:9,5!important;stroke-dashoffset:900;animation:dash 50s linear infinite;stroke-linecap:round;}#chatgpt-mermaid-_r_nk_ .edge-animation-fast{stroke-dasharray:9,5!important;stroke-dashoffset:900;animation:dash 20s linear infinite;stroke-linecap:round;}#chatgpt-mermaid-_r_nk_ .error-icon{fill:rgb(48, 48, 48);}#chatgpt-mermaid-_r_nk_ .error-text{fill:rgb(237, 237, 237);stroke:rgb(237, 237, 237);}#chatgpt-mermaid-_r_nk_ .edge-thickness-normal{stroke-width:1px;}#chatgpt-mermaid-_r_nk_ .edge-thickness-thick{stroke-width:3.5px;}#chatgpt-mermaid-_r_nk_ .edge-pattern-solid{stroke-dasharray:0;}#chatgpt-mermaid-_r_nk_ .edge-thickness-invisible{stroke-width:0;fill:none;}#chatgpt-mermaid-_r_nk_ .edge-pattern-dashed{stroke-dasharray:3;}#chatgpt-mermaid-_r_nk_ .edge-pattern-dotted{stroke-dasharray:2;}#chatgpt-mermaid-_r_nk_ .marker{fill:rgb(175, 175, 175);stroke:rgb(175, 175, 175);}#chatgpt-mermaid-_r_nk_ .marker.cross{stroke:rgb(175, 175, 175);}#chatgpt-mermaid-_r_nk_ svg{font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";font-size:16px;}#chatgpt-mermaid-_r_nk_ p{margin:0;}#chatgpt-mermaid-_r_nk_ .entityBox{fill:rgb(9, 23, 44);stroke:rgb(31, 78, 148);}#chatgpt-mermaid-_r_nk_ .relationshipLabelBox{fill:rgb(48, 48, 48);opacity:0.7;background-color:rgb(48, 48, 48);}#chatgpt-mermaid-_r_nk_ .relationshipLabelBox rect{opacity:0.5;}#chatgpt-mermaid-_r_nk_ .labelBkg{background-color:rgba(48, 48, 48, 0.5);}#chatgpt-mermaid-_r_nk_ .edgeLabel{background-color:rgb(0, 0, 0);}#chatgpt-mermaid-_r_nk_ .edgeLabel .label rect{fill:rgb(0, 0, 0);}#chatgpt-mermaid-_r_nk_ .edgeLabel .label text{fill:rgb(237, 237, 237);}#chatgpt-mermaid-_r_nk_ .edgeLabel .label{fill:rgb(31, 78, 148);font-size:14px;}#chatgpt-mermaid-_r_nk_ .label{font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";color:rgb(237, 237, 237);}#chatgpt-mermaid-_r_nk_ .edge-pattern-dashed{stroke-dasharray:8,8;}#chatgpt-mermaid-_r_nk_ .node rect,#chatgpt-mermaid-_r_nk_ .node circle,#chatgpt-mermaid-_r_nk_ .node ellipse,#chatgpt-mermaid-_r_nk_ .node polygon{fill:rgb(9, 23, 44);stroke:rgb(31, 78, 148);stroke-width:1px;}#chatgpt-mermaid-_r_nk_ .relationshipLine{stroke:rgb(175, 175, 175);stroke-width:1px;fill:none;}#chatgpt-mermaid-_r_nk_ .marker{fill:none!important;stroke:rgb(175, 175, 175)!important;stroke-width:1;}#chatgpt-mermaid-_r_nk_ [data-look=neo].labelBkg{background-color:rgba(48, 48, 48, 0.5);}#chatgpt-mermaid-_r_nk_ .node .neo-node{stroke:rgb(31, 78, 148);}#chatgpt-mermaid-_r_nk_ [data-look="neo"].node rect,#chatgpt-mermaid-_r_nk_ [data-look="neo"].cluster rect,#chatgpt-mermaid-_r_nk_ [data-look="neo"].node polygon{stroke:url(#chatgpt-mermaid-_r_nk_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_nk_ [data-look="neo"].swimlane.cluster rect{filter:none;}#chatgpt-mermaid-_r_nk_ [data-look="neo"].node path{stroke:url(#chatgpt-mermaid-_r_nk_-gradient);stroke-width:1px;}#chatgpt-mermaid-_r_nk_ [data-look="neo"].node .outer-path{filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_nk_ [data-look="neo"].node .neo-line path{stroke:rgb(31, 78, 148);filter:none;}#chatgpt-mermaid-_r_nk_ [data-look="neo"].node circle{stroke:url(#chatgpt-mermaid-_r_nk_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_nk_ [data-look="neo"].node circle .state-start{fill:#000000;}#chatgpt-mermaid-_r_nk_ [data-look="neo"].icon-shape .icon{fill:url(#chatgpt-mermaid-_r_nk_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_nk_ [data-look="neo"].icon-shape .icon-neo path{stroke:url(#chatgpt-mermaid-_r_nk_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_nk_ :root{--mermaid-font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";}TENANTAPP_USERAGENTAGENT_VERSIONDEPLOYMENTAGENT_CAPABILITYSKILLSKILL_VERSIONTOOLMODEL_CONFIGRUNTIME_ENVAGENT_SESSIONAGENT_TASKAGENT_EVENTWORKFLOW_VERSIONAUDIT_LOGcontainsownsversionsdeployedbindsversionsreferencedselectedhostsrunscontainsemitsincludesrecords





4.2 核心数据库 DDL
以下为 PostgreSQL 首期核心表结构，采用 UUID 主键、JSONB 配置、软删除和租户隔离设计。
研发可作为初始建表基线
1. 租户与用户

CREATE EXTENSION IF NOT EXISTS pgcrypto;

CREATE TABLE tenant (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_code VARCHAR(64) NOT NULL UNIQUE,
    tenant_name VARCHAR(128) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'active',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE app_user (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id UUID NOT NULL REFERENCES tenant(id),
    external_user_id VARCHAR(128),
    username VARCHAR(128) NOT NULL,
    email VARCHAR(255),
    status VARCHAR(20) NOT NULL DEFAULT 'active',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (tenant_id, username),
    UNIQUE (tenant_id, external_user_id)
);

CREATE TABLE role (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id UUID REFERENCES tenant(id),
    role_code VARCHAR(64) NOT NULL,
    role_name VARCHAR(128) NOT NULL,
    UNIQUE (tenant_id, role_code)
);

CREATE TABLE user_role (
    user_id UUID NOT NULL REFERENCES app_user(id),
    role_id UUID NOT NULL REFERENCES role(id),
    PRIMARY KEY (user_id, role_id)
);



2. Agent 主表及版本表

CREATE TABLE agent (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id UUID NOT NULL REFERENCES tenant(id),
    agent_code VARCHAR(100) NOT NULL,
    name VARCHAR(128) NOT NULL,
    description TEXT,
    agent_type VARCHAR(32) NOT NULL,
    owner_id UUID REFERENCES app_user(id),
    status VARCHAR(20) NOT NULL DEFAULT 'draft',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    deleted_at TIMESTAMPTZ,
    UNIQUE (tenant_id, agent_code)
);

CREATE INDEX idx_agent_tenant_status
ON agent(tenant_id, status);

CREATE TABLE agent_version (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id UUID NOT NULL REFERENCES tenant(id),
    agent_id UUID NOT NULL REFERENCES agent(id),
    version VARCHAR(32) NOT NULL,
    definition_schema_version VARCHAR(32) NOT NULL,
    definition JSONB NOT NULL,
    checksum VARCHAR(128) NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'draft',
    created_by UUID REFERENCES app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (agent_id, version),
    UNIQUE (agent_id, checksum)
);

CREATE INDEX idx_agent_version_definition
ON agent_version USING GIN(definition);



3. 模型中心

CREATE TABLE model_config (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id UUID NOT NULL REFERENCES tenant(id),
    provider VARCHAR(64) NOT NULL,
    model_name VARCHAR(128) NOT NULL,
    endpoint VARCHAR(512),
    credential_ref VARCHAR(256),
    capabilities JSONB NOT NULL DEFAULT '[]',
    default_parameters JSONB NOT NULL DEFAULT '{}',
    status VARCHAR(20) NOT NULL DEFAULT 'active',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (tenant_id, provider, model_name)
);



4. Skill 中心

CREATE TABLE skill (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id UUID NOT NULL REFERENCES tenant(id),
    skill_code VARCHAR(100) NOT NULL,
    name VARCHAR(128) NOT NULL,
    description TEXT,
    skill_type VARCHAR(32) NOT NULL,
    owner_id UUID REFERENCES app_user(id),
    status VARCHAR(20) NOT NULL DEFAULT 'draft',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (tenant_id, skill_code)
);

CREATE TABLE skill_version (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    skill_id UUID NOT NULL REFERENCES skill(id),
    version VARCHAR(32) NOT NULL,
    input_schema JSONB NOT NULL,
    output_schema JSONB NOT NULL,
    implementation JSONB NOT NULL,
    checksum VARCHAR(128),
    status VARCHAR(20) NOT NULL DEFAULT 'draft',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (skill_id, version)
);



5. Tool / MCP 注册中心

CREATE TABLE tool_registry (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id UUID NOT NULL REFERENCES tenant(id),
    tool_code VARCHAR(100) NOT NULL,
    name VARCHAR(128) NOT NULL,
    description TEXT,
    tool_type VARCHAR(32) NOT NULL,
    input_schema JSONB NOT NULL,
    output_schema JSONB,
    endpoint VARCHAR(512),
    credential_ref VARCHAR(256),
    permission_policy JSONB NOT NULL DEFAULT '{}',
    status VARCHAR(20) NOT NULL DEFAULT 'active',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (tenant_id, tool_code)
);

CREATE TABLE mcp_server (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id UUID NOT NULL REFERENCES tenant(id),
    server_code VARCHAR(100) NOT NULL,
    name VARCHAR(128) NOT NULL,
    transport VARCHAR(32) NOT NULL,
    endpoint VARCHAR(512),
    credential_ref VARCHAR(256),
    configuration JSONB NOT NULL DEFAULT '{}',
    status VARCHAR(20) NOT NULL DEFAULT 'active',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (tenant_id, server_code)
);



6. Agent 能力绑定

CREATE TABLE agent_capability (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    agent_version_id UUID NOT NULL
        REFERENCES agent_version(id),
    capability_type VARCHAR(24) NOT NULL,
    capability_id UUID NOT NULL,
    capability_version_id UUID,
    config JSONB NOT NULL DEFAULT '{}',
    permission_scope JSONB NOT NULL DEFAULT '{}',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (
        agent_version_id,
        capability_type,
        capability_id
    )
);

CREATE INDEX idx_agent_capability_version
ON agent_capability(agent_version_id);



说明：这里的 capability_id 和 capability_version_id 采用多态引用，无法依靠普通外键保证引用完整性。生产实现应在服务层校验，也可以按 Skill、Tool、MCP 分成独立关联表。

7. Runtime 环境及发布记录

CREATE TABLE runtime_env (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id UUID NOT NULL REFERENCES tenant(id),
    env_code VARCHAR(32) NOT NULL,
    env_name VARCHAR(128) NOT NULL,
    deployment_mode VARCHAR(20) NOT NULL,
    region VARCHAR(64),
    runtime_version VARCHAR(64),
    connection_status VARCHAR(20) NOT NULL DEFAULT 'offline',
    config JSONB NOT NULL DEFAULT '{}',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (tenant_id, env_code)
);

CREATE TABLE agent_deployment (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id UUID NOT NULL REFERENCES tenant(id),
    agent_id UUID NOT NULL REFERENCES agent(id),
    agent_version_id UUID NOT NULL REFERENCES agent_version(id),
    runtime_env_id UUID NOT NULL REFERENCES runtime_env(id),
    status VARCHAR(24) NOT NULL DEFAULT 'pending',
    rollout_percent INTEGER NOT NULL DEFAULT 100
        CHECK (rollout_percent BETWEEN 0 AND 100),
    deployed_at TIMESTAMPTZ,
    created_by UUID REFERENCES app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_deployment_agent_env
ON agent_deployment(agent_id, runtime_env_id);



8. 会话、任务和运行事件

CREATE TABLE agent_session (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id UUID NOT NULL REFERENCES tenant(id),
    agent_id UUID NOT NULL REFERENCES agent(id),
    agent_version_id UUID NOT NULL REFERENCES agent_version(id),
    user_id UUID REFERENCES app_user(id),
    runtime_env_id UUID REFERENCES runtime_env(id),
    external_session_id VARCHAR(128),
    status VARCHAR(24) NOT NULL DEFAULT 'active',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE agent_task (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id UUID NOT NULL REFERENCES tenant(id),
    session_id UUID NOT NULL REFERENCES agent_session(id),
    task_type VARCHAR(32) NOT NULL DEFAULT 'agent',
    status VARCHAR(24) NOT NULL DEFAULT 'queued',
    input_summary JSONB,
    output_summary JSONB,
    input_tokens BIGINT NOT NULL DEFAULT 0,
    output_tokens BIGINT NOT NULL DEFAULT 0,
    cost_amount NUMERIC(18,8) NOT NULL DEFAULT 0,
    started_at TIMESTAMPTZ,
    finished_at TIMESTAMPTZ,
    error_code VARCHAR(64),
    error_message TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_task_tenant_created
ON agent_task(tenant_id, created_at DESC);

CREATE INDEX idx_task_session
ON agent_task(session_id);

CREATE TABLE agent_event (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenant(id),
    task_id UUID NOT NULL REFERENCES agent_task(id),
    sequence_no BIGINT NOT NULL,
    event_type VARCHAR(64) NOT NULL,
    payload JSONB NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE(task_id, sequence_no)
);

CREATE INDEX idx_event_task_sequence
ON agent_event(task_id, sequence_no);



9. 审计日志

CREATE TABLE audit_log (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenant(id),
    user_id UUID REFERENCES app_user(id),
    action VARCHAR(64) NOT NULL,
    resource_type VARCHAR(64) NOT NULL,
    resource_id VARCHAR(128) NOT NULL,
    before_data JSONB,
    after_data JSONB,
    request_id VARCHAR(128),
    source_ip INET,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_audit_tenant_time
ON audit_log(tenant_id, created_at DESC);



4.3 数据库后续补充项
上述是首期核心 DDL，不代表全部生产表结构。正式开发前还需要补充：
数据域	待增加表
Workflow	workflow、workflow_version、workflow_node
知识库	knowledge_base、document、document_chunk
测试评估	evaluation_dataset、evaluation_case、evaluation_run
发布审批	deployment_approval、deployment_history
密钥安全	credential_metadata、secret_binding
多租户授权	resource_permission、department
成本管理	model_usage、billing_record
异步任务	task_queue、task_retry
运行环境	runtime_instance、runtime_heartbeat

特别注意：
- 所有租户业务表必须统一执行 tenant_id 数据隔离。
- 生产环境建议开启 PostgreSQL Row Level Security 作为纵深防御。
- credential_ref 只能引用外部密钥管理服务中的凭据。
- 运行日志必须考虑分区、保留周期和脱敏。
- Session、Task、Event 建议采用独立的数据保留策略。
- 所有时间字段使用 TIMESTAMPTZ，统一以 UTC 存储。

第五部分：API 接口设计
5.1 API 设计原则
采用 REST API + SSE 事件推送。

统一接口前缀：
/api/v1


统一响应结构：
{
  "code": "SUCCESS",
  "message": "success",
  "request_id": "req_001",
  "data": {}
}


错误响应：
{
  "code": "AGENT_VERSION_NOT_FOUND",
  "message": "Agent version does not exist",
  "request_id": "req_002",
  "data": null
}


所有请求需要：
- 用户身份认证。
- 租户身份验证。
- 资源级权限检查。
- 请求 ID。
- 幂等控制（针对发布、执行等关键接口）。
- 审计日志。
5.2 Agent 管理接口
API	Method	说明
/agents	GET	Agent 列表
/agents	POST	创建 Agent
/agents/{id}	GET	查询详情
/agents/{id}	PUT	修改草稿
/agents/{id}	DELETE	删除草稿
/agents/{id}/copy	POST	复制 Agent
/agents/{id}/versions	GET	版本列表
/agents/{id}/versions	POST	创建版本
/agents/{id}/validate	POST	配置校验

创建 Agent 示例：
POST /api/v1/agents


{
  "name": "智能运维Agent",
  "agent_type": "workflow",
  "description": "充电设备故障诊断",
  "business_domain": "smart_om"
}


5.3 Agent Builder 接口
API	Method	说明
/models	GET	获取可用模型
/skills	GET	获取 Skill 列表
/tools	GET	获取 Tool 列表
/mcp-servers	GET	获取 MCP 服务
/knowledge-bases	GET	获取知识库
/agents/{id}/definition	GET	获取 Agent 定义
/agents/{id}/definition	PUT	保存 Agent 草稿

保存 Agent Definition 示例：
{
  "schema_version": "1.0",
  "agent": {
    "name": "智能运维Agent",
    "type": "chat"
  },
  "model": {
    "model_config_id": "model-uuid",
    "parameters": {
      "temperature": 0.2,
      "max_tokens": 4096
    }
  },
  "prompt": {
    "system": "你是充电设备故障诊断专家。"
  },
  "capabilities": [
    {
      "type": "skill",
      "code": "device_diagnosis",
      "version": "1.0.0"
    },
    {
      "type": "tool",
      "code": "device_log_query",
      "version": "1.0.0"
    }
  ],
  "execution_policy": {
    "timeout_seconds": 120,
    "max_turns": 10,
    "approval_required": true
  }
}


5.4 Workflow 接口
API	Method	说明
/workflows	POST	创建流程
/workflows/{id}	GET	查询流程
/workflows/{id}	PUT	更新草稿
/workflows/{id}/validate	POST	流程校验
/workflows/{id}/versions	POST	创建版本
/workflows/{id}/test	POST	流程测试
/workflows/{id}/publish	POST	发布流程

Workflow Definition 示例：
{
  "workflow_id": "wf_001",
  "nodes": [
    {
      "id": "start",
      "type": "start",
      "config": {}
    },
    {
      "id": "query_device",
      "type": "tool",
      "config": {
        "tool_code": "device_query"
      }
    },
    {
      "id": "diagnose",
      "type": "agent",
      "config": {
        "agent_code": "om_agent"
      }
    },
    {
      "id": "end",
      "type": "end",
      "config": {}
    }
  ],
  "edges": [
    {"source": "start", "target": "query_device"},
    {"source": "query_device", "target": "diagnose"},
    {"source": "diagnose", "target": "end"}
  ]
}


5.5 Runtime 执行接口
API	Method	说明
/runtime/execute	POST	启动 Agent 任务
/runtime/tasks/{id}	GET	查询任务
/runtime/tasks/{id}/events	GET	SSE 事件
/runtime/tasks/{id}/cancel	POST	取消任务
/runtime/sessions	POST	创建会话
/runtime/sessions/{id}	GET	查询会话

执行请求：
POST /api/v1/runtime/execute
Idempotency-Key: request-001


{
  "agent_id": "agent-uuid",
  "deployment_id": "deployment-uuid",
  "session_id": null,
  "input": {
    "message": "分析设备EVSE001离线原因"
  },
  "metadata": {
    "source": "web"
  }
}


响应：
{
  "task_id": "task-uuid",
  "session_id": "session-uuid",
  "status": "queued"
}


事件流：
event: task.started
data: {"task_id":"task-uuid"}

event: agent.thinking
data: {"stage":"diagnosis"}

event: tool.started
data: {"tool":"device_log_query"}

event: tool.completed
data: {"status":"success"}

event: task.completed
data: {"status":"success"}


这里的事件名称是平台自己的统一事件协议，由 DSH Adapter 将底层通知映射为统一事件，不应假设这些事件名称就是 DSH 原生通知名称。
5.6 发布及部署接口
API	Method	说明
/deployments	POST	创建部署
/deployments/{id}	GET	查询部署
/deployments/{id}/approve	POST	审批
/deployments/{id}/promote	POST	灰度升级
/deployments/{id}/rollback	POST	回滚
/runtime-environments	GET	环境列表
/runtime-environments	POST	注册环境
/runtime-environments/{id}/heartbeat	POST	Runtime 心跳

5.7 Runtime Agent 连接协议
对于私有环境，不建议让控制平面直接向客户内部 DSH Runtime 发起公网调用。

建议私有 Runtime Gateway 主动建立长连接或基于消息队列的安全通道。

消息类型：
runtime.register
runtime.heartbeat
deployment.sync
task.dispatch
task.accepted
task.event
task.completed
task.failed
task.cancel


所有消息必须包含：
- tenant_id
- runtime_env_id
- request_id
- message_id
- timestamp
- signature / authentication context
这样可以同时满足云端管理和私有化运行需求。

第六部分：研发任务分解及项目实施计划
6.1 研发工作包 WBS
建议拆分成 10 个工作包，分别明确交付物和责任领域。
WP	工作包	主要研发任务	优先级
WP01	DSH 技术集成	SDK、Profile、Plugin、Runtime Adapter	P0
WP02	平台基础框架	登录、租户、权限、组织	P0
WP03	Agent 管理	CRUD、Definition、版本管理	P0
WP04	Agent Builder	配置式构建、Prompt、模型	P0
WP05	能力中心	Skill、Tool、MCP 注册管理	P0
WP06	Runtime 执行	Worker、调度、Session、事件	P0
WP07	Workflow Builder	画布、节点、流程执行	P1
WP08	发布中心	测试、审批、灰度、回滚	P0
WP09	运营中心	监控、成本、日志、评估	P1
WP10	Hybrid 部署	云端、私有环境、安全连接	P1

6.2 研发任务进一步拆解
WP	子任务	研发交付件	验收条件
WP01	DSH SDK 接入	SDK Client	可启动并驱动 DSH
WP01	Profile 管理	Runtime Profile 模板	可固定运行配置
WP01	Plugin 扩展	自研 Plugin Bundle	可加载自研能力
WP01	事件订阅	Event Adapter	可接收执行事件
WP02	用户管理	User API	登录、用户查询
WP02	权限管理	RBAC API	资源级鉴权
WP03	Agent CRUD	Agent API	完成增删改查
WP03	版本管理	Version Service	快照及版本不可变
WP04	Builder	Web 页面	可创建 Agent
WP04	Definition	JSON Schema	配置校验通过
WP05	Skill Registry	Skill API	注册和版本管理
WP05	Tool Registry	Tool API	工具注册、授权
WP05	MCP Registry	MCP API	服务接入和调用
WP06	Runtime Scheduler	调度服务	任务正确分配
WP06	Runtime Worker	Worker 服务	任务正常执行
WP06	Session	Session Service	会话持久化
WP07	Workflow Canvas	React Flow 页面	节点连线、保存
WP07	Workflow Engine	流程执行服务	流程正确运行
WP08	发布审批	Deployment API	审批流程完成
WP08	回滚	Rollback Service	可恢复旧版本
WP09	日志监控	Observability	执行链路可追溯
WP09	成本统计	Usage Service	Token 成本可统计
WP10	云端部署	Cloud Runtime	可运行 Agent
WP10	私有部署	Private Runtime	可安全连接控制面

6.3 10 周研发里程碑
建议将基础平台与 Workflow 完整建设分开，10 周先完成基础平台 MVP，Workflow 拖拽能力交付基础版本。
项目里程碑计划
以下为建议计划，按研发并行实施，实际工期以技术预研结果为准。
时间	关键任务	交付里程碑
W1-W2	DSH 技术验证、架构和原型	G1 技术可行性评审
W3-W4	平台框架、Agent CRUD、Builder	G2 Agent 可配置
W5-W6	Skill/MCP、Adapter、Runtime	G3 Agent 可运行
W7-W8	发布、版本、基础 Workflow	G4 Agent 可发布
W9-W10	运营、业务 POC、集成测试	G5 MVP 验收


第二阶段再安排 4～6 周，完善 Workflow 并行、循环、人工审批、可视化执行调试和多 Agent 协作。
6.4 团队资源配置
角色	人数	主要负责
项目经理	1	项目整体推进
产品经理	1	PRD、流程、验收
技术架构师	1	DSH 集成及架构
前端工程师	2	Builder、管理端、画布
后端工程师	2	管理服务、数据库、API
AI 工程师	2	DSH、Skill、MCP、Workflow
测试工程师	1	功能、集成、性能
DevOps/SRE	1	云和私有环境部署

11 人
建议完整团队配置


10 周
基础 MVP 目标周期



6.5 项目验收标准
建议将项目验收划分为五个维度：
维度	核心验收指标	验收要求
Agent 构建	创建、配置、保存	不修改 DSH 源码
能力复用	Skill、Tool、MCP	能被多个 Agent 引用
Agent 运行	执行、会话、事件	完整运行闭环
生命周期	版本、发布、回滚	版本可追溯
企业治理	权限、隔离、审计	通过安全验收

建议额外设置以下非功能验收项，具体数值由技术团队在预研后确定：
- 并发任务数及峰值吞吐量。
- Runtime 启动时间和任务响应时间。
- 任务异常恢复和消息重复处理。
- 多租户数据隔离。
- 私有 Runtime 断网及重连。
- 日志、事件和数据保留周期。
- 模型调用失败后的降级策略。

第七部分：重点技术风险与架构决策
这里我特别列出六个需要在正式研发前确认的问题。
风险点	我的建议	决策时间
DSH 是否支持多业务 Agent 动态加载	先验证 Profile、Patch、SDK 的组合方式	W1
Workflow 是否复用 DSH	优先评估现有 Workflow 能力，避免重复建设	W1
Runtime 如何隔离	按租户、Agent、任务风险分层隔离	W2
Agent 配置如何转换	建立平台标准 Definition 和 Adapter	W2
Hybrid 如何同步配置	控制面下发签名版本包，数据面主动拉取	W2
多 Agent 如何协作	先通过 Workflow 调度，后续再扩展自主协作	第二阶段

另外，数据库 DDL 还需在正式开发前做一次完整的数据一致性评审，尤其是多租户复合外键、RLS 策略、能力版本引用、并发发布锁和事件表分区。
第八部分：首期项目建议如何启动
建议项目启动后，先做一个两周的技术预研与产品设计冲刺。
前两周启动任务清单
启动任务完成情况
0/15



DSH 技术验证
[ ] 拉取并固定 DSH 版本及依赖
[ ] 跑通 TypeScript SDK 和 JSON-RPC
[ ] 验证 Profile / Patch / Plugin 扩展
[ ] 验证 Session、事件和生命周期
[ ] 验证 Skill、MCP、Workflow 复用

产品及架构设计
[ ] 完成 Agent Builder 原型
[ ] 完成 Workflow Builder 原型
[ ] 确定 Agent Definition Schema
[ ] 完成 Hybrid 部署架构
[ ] 完成权限及数据隔离设计

项目准备
[ ] 确认项目团队及责任人
[ ] 建立代码仓库和 CI 流水线
[ ] 准备开发、测试环境
[ ] 确定智能运维 POC 场景
[ ] 组织技术架构评审


首期业务试点建议
建议以「智能运维 Agent」作为平台首个正式业务应用，具体完成以下闭环：
#chatgpt-mermaid-_r_qp_{font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";font-size:16px;fill:rgb(237, 237, 237);}@keyframes edge-animation-frame{from{stroke-dashoffset:0;}}@keyframes dash{to{stroke-dashoffset:0;}}#chatgpt-mermaid-_r_qp_ .edge-animation-slow{stroke-dasharray:9,5!important;stroke-dashoffset:900;animation:dash 50s linear infinite;stroke-linecap:round;}#chatgpt-mermaid-_r_qp_ .edge-animation-fast{stroke-dasharray:9,5!important;stroke-dashoffset:900;animation:dash 20s linear infinite;stroke-linecap:round;}#chatgpt-mermaid-_r_qp_ .error-icon{fill:rgb(48, 48, 48);}#chatgpt-mermaid-_r_qp_ .error-text{fill:rgb(237, 237, 237);stroke:rgb(237, 237, 237);}#chatgpt-mermaid-_r_qp_ .edge-thickness-normal{stroke-width:1px;}#chatgpt-mermaid-_r_qp_ .edge-thickness-thick{stroke-width:3.5px;}#chatgpt-mermaid-_r_qp_ .edge-pattern-solid{stroke-dasharray:0;}#chatgpt-mermaid-_r_qp_ .edge-thickness-invisible{stroke-width:0;fill:none;}#chatgpt-mermaid-_r_qp_ .edge-pattern-dashed{stroke-dasharray:3;}#chatgpt-mermaid-_r_qp_ .edge-pattern-dotted{stroke-dasharray:2;}#chatgpt-mermaid-_r_qp_ .marker{fill:rgb(175, 175, 175);stroke:rgb(175, 175, 175);}#chatgpt-mermaid-_r_qp_ .marker.cross{stroke:rgb(175, 175, 175);}#chatgpt-mermaid-_r_qp_ svg{font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";font-size:16px;}#chatgpt-mermaid-_r_qp_ p{margin:0;}#chatgpt-mermaid-_r_qp_ .label{font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";color:rgb(237, 237, 237);}#chatgpt-mermaid-_r_qp_ .cluster-label text{fill:rgb(237, 237, 237);}#chatgpt-mermaid-_r_qp_ .cluster-label span{color:rgb(237, 237, 237);}#chatgpt-mermaid-_r_qp_ .cluster-label span p{background-color:transparent;}#chatgpt-mermaid-_r_qp_ .label text,#chatgpt-mermaid-_r_qp_ span{fill:rgb(237, 237, 237);color:rgb(237, 237, 237);}#chatgpt-mermaid-_r_qp_ .node rect,#chatgpt-mermaid-_r_qp_ .node circle,#chatgpt-mermaid-_r_qp_ .node ellipse,#chatgpt-mermaid-_r_qp_ .node polygon,#chatgpt-mermaid-_r_qp_ .node path{fill:rgb(9, 23, 44);stroke:rgb(31, 78, 148);stroke-width:1px;}#chatgpt-mermaid-_r_qp_ .rough-node .label text,#chatgpt-mermaid-_r_qp_ .node .label text,#chatgpt-mermaid-_r_qp_ .image-shape .label,#chatgpt-mermaid-_r_qp_ .icon-shape .label{text-anchor:middle;}#chatgpt-mermaid-_r_qp_ .node .katex path{fill:#000;stroke:#000;stroke-width:1px;}#chatgpt-mermaid-_r_qp_ .rough-node .label,#chatgpt-mermaid-_r_qp_ .node .label,#chatgpt-mermaid-_r_qp_ .image-shape .label,#chatgpt-mermaid-_r_qp_ .icon-shape .label{text-align:center;}#chatgpt-mermaid-_r_qp_ .node.clickable{cursor:pointer;}#chatgpt-mermaid-_r_qp_ .root .anchor path{fill:rgb(175, 175, 175)!important;stroke-width:0;stroke:rgb(175, 175, 175);}#chatgpt-mermaid-_r_qp_ .arrowheadPath{fill:rgb(175, 175, 175);}#chatgpt-mermaid-_r_qp_ .edgePath .path{stroke:rgb(175, 175, 175);stroke-width:1px;}#chatgpt-mermaid-_r_qp_ .flowchart-link{stroke:rgb(175, 175, 175);fill:none;}#chatgpt-mermaid-_r_qp_ .edgeLabel{background-color:rgb(0, 0, 0);text-align:center;}#chatgpt-mermaid-_r_qp_ .edgeLabel p{background-color:rgb(0, 0, 0);}#chatgpt-mermaid-_r_qp_ .edgeLabel rect{opacity:0.5;background-color:rgb(0, 0, 0);fill:rgb(0, 0, 0);}#chatgpt-mermaid-_r_qp_ .labelBkg{background-color:rgba(0, 0, 0, 0.5);}#chatgpt-mermaid-_r_qp_ .cluster rect{fill:rgb(48, 48, 48);stroke:rgba(255, 255, 255, 0.15);stroke-width:1px;}#chatgpt-mermaid-_r_qp_ .cluster text{fill:rgb(237, 237, 237);}#chatgpt-mermaid-_r_qp_ .cluster span{color:rgb(237, 237, 237);}#chatgpt-mermaid-_r_qp_ div.mermaidTooltip{position:absolute;text-align:center;max-width:200px;padding:2px;font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";font-size:12px;background:rgb(48, 48, 48);border:1px solid rgba(255, 255, 255, 0.15);border-radius:2px;pointer-events:none;z-index:100;}#chatgpt-mermaid-_r_qp_ .flowchartTitleText{text-anchor:middle;font-size:18px;fill:rgb(237, 237, 237);}#chatgpt-mermaid-_r_qp_ rect.text{fill:none;stroke-width:0;}#chatgpt-mermaid-_r_qp_ .icon-shape,#chatgpt-mermaid-_r_qp_ .image-shape{background-color:rgb(0, 0, 0);text-align:center;}#chatgpt-mermaid-_r_qp_ .icon-shape p,#chatgpt-mermaid-_r_qp_ .image-shape p{background-color:rgb(0, 0, 0);padding:2px;}#chatgpt-mermaid-_r_qp_ .icon-shape .label rect,#chatgpt-mermaid-_r_qp_ .image-shape .label rect{opacity:0.5;background-color:rgb(0, 0, 0);fill:rgb(0, 0, 0);}#chatgpt-mermaid-_r_qp_ .label-icon{display:inline-block;height:1em;overflow:visible;vertical-align:-0.125em;}#chatgpt-mermaid-_r_qp_ .node .label-icon path{fill:currentColor;stroke:revert;stroke-width:revert;}#chatgpt-mermaid-_r_qp_ .node .neo-node{stroke:rgb(31, 78, 148);}#chatgpt-mermaid-_r_qp_ [data-look="neo"].node rect,#chatgpt-mermaid-_r_qp_ [data-look="neo"].cluster rect,#chatgpt-mermaid-_r_qp_ [data-look="neo"].node polygon{stroke:url(#chatgpt-mermaid-_r_qp_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_qp_ [data-look="neo"].swimlane.cluster rect{filter:none;}#chatgpt-mermaid-_r_qp_ [data-look="neo"].node path{stroke:url(#chatgpt-mermaid-_r_qp_-gradient);stroke-width:1px;}#chatgpt-mermaid-_r_qp_ [data-look="neo"].node .outer-path{filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_qp_ [data-look="neo"].node .neo-line path{stroke:rgb(31, 78, 148);filter:none;}#chatgpt-mermaid-_r_qp_ [data-look="neo"].node circle{stroke:url(#chatgpt-mermaid-_r_qp_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_qp_ [data-look="neo"].node circle .state-start{fill:#000000;}#chatgpt-mermaid-_r_qp_ [data-look="neo"].icon-shape .icon{fill:url(#chatgpt-mermaid-_r_qp_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_qp_ [data-look="neo"].icon-shape .icon-neo path{stroke:url(#chatgpt-mermaid-_r_qp_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_qp_ .node text{font-size:14px;font-weight:600;letter-spacing:normal;fill:rgb(153, 206, 255);}#chatgpt-mermaid-_r_qp_ .edgeLabels text{font-size:13px;font-weight:600;letter-spacing:-0.08px;fill:rgb(153, 206, 255);}#chatgpt-mermaid-_r_qp_ .node tspan[font-weight="normal"],#chatgpt-mermaid-_r_qp_ .edgeLabels tspan[font-weight="normal"]{font-weight:600;}#chatgpt-mermaid-_r_qp_ .edgeLabel .label rect{opacity:1;rx:13px;ry:13px;fill:rgb(0, 14, 26);stroke:rgb(26, 62, 95);stroke-width:1px;}#chatgpt-mermaid-_r_qp_ .node rect,#chatgpt-mermaid-_r_qp_ .node circle,#chatgpt-mermaid-_r_qp_ .node ellipse,#chatgpt-mermaid-_r_qp_ .node polygon,#chatgpt-mermaid-_r_qp_ .node path{fill:rgb(0, 40, 77);stroke:rgba(255, 255, 255, 0.1);stroke-width:1px;}#chatgpt-mermaid-_r_qp_ .node rect{rx:16px;ry:16px;}#chatgpt-mermaid-_r_qp_ .mermaid-decision .label-container{fill:rgb(0, 14, 26);stroke:rgb(26, 62, 95);stroke-dasharray:2,2;}#chatgpt-mermaid-_r_qp_ .edgePaths .flowchart-link{stroke:rgb(175, 175, 175);stroke-width:1px;stroke-linecap:round;stroke-linejoin:round;}#chatgpt-mermaid-_r_qp_ .marker{fill:rgb(175, 175, 175);stroke:rgb(175, 175, 175);}#chatgpt-mermaid-_r_qp_ :root{--mermaid-font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";}研发登录 Agent 平台创建智能运维 Agent配置模型和 Prompt绑定日志分析 Skill绑定设备查询 MCP关联运维知识库配置测试集执行测试质量达标？创建 Agent 版本发布到测试环境业务人员使用发布生产环境查看执行和成本否是





这一个场景可以同时验证平台的核心产品能力和技术架构。

第九部分：正式立项时的关键决策建议
从产品和项目管理视角，我建议把以下事项列入架构评审决策清单，而不是留到研发过程中临时决定。
决策事项	建议方案
Agent 构建模式	配置式 + Workflow + 专业开发
底层 Runtime	DSH，Adapter 解耦
Workflow	优先复用 DSH 现有能力，必要时补充编排服务
Hybrid	统一控制面 + 云/私有数据面
Agent 定义	自研标准化 Definition
Skill	统一注册、版本及权限
MCP	统一注册、鉴权和审计
数据管理	PostgreSQL + 独立业务数据面
运行监控	OpenTelemetry + 统一事件模型
发布模式	版本快照 + 审批 + 灰度 + 回滚
安全管理	RBAC + 资源授权 + 沙箱

我认为最重要的三个架构原则：
1. 不要让平台依赖 DSH 的内部数据结构，Agent Definition 必须由自己掌握。
2. 不要让 Agent、Skill、Workflow 变成相互独立的烟囱，必须形成统一的能力资产体系。
3. 不要让 Hybrid 变成两套系统，必须保持一套控制面、多套可独立运行的数据面。
最终项目交付基线
EAP V1.0 项目交付目标
建议立项基线
产品交付
- Agent 管理工作台。
- 配置式 Agent Builder。
- 基础 Workflow Builder。
- Skill / Tool / MCP 中心。
- 模型和知识库管理。
- 版本、发布和运营中心。
技术交付
- 自研 Agent Definition。
- DSH Adapter。
- Runtime Worker 和调度。
- PostgreSQL 数据模型。
- REST API 和 SSE 事件协议。
- 云端及私有 Runtime 部署方案。
业务交付
- 智能运维 Agent POC。
- 智能客服等第二批 Agent 接入模板。
- 通用 Skill 和 MCP 资产。
- Agent 测试集和验收报告。

官方技术依据
本方案涉及 DSH 的技术接口和能力复用，研发立项时应以对应固定版本的官方源码及文档为准：
- DSH 官方源码仓库
- DSH 架构与 Profile / Bundle 设计
- DSH SDK 接入机制
- DSH JSON-RPC 协议
- DSH 各能力模块目录
最后一个项目管理建议：

不要把「10 周完成 Agent 管理平台」作为唯一项目目标。应当把它拆成两个独立的交付结果：
- 平台建设目标： 企业能够自主创建、管理、发布和运营 Agent。
- 业务应用目标： 至少一个真实业务 Agent 在平台上完成端到端运行并通过业务验收。