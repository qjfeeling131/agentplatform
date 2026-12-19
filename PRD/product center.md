商品中心详细设计 V2.0
版本： V2.0
技术基线： Java 21 + Spring Boot 3.x + PostgreSQL 16+ + Maven + Docker
架构模式： 微服务部署、内部模块化、轻量 DDD + 六边形架构

本轮从概要规划进入研发设计，重点把商品中心落实为可实施的技术方案。按照此前确定的边界，商品中心负责商品主数据、SKU、商品发布、渠道授权和复杂定价；库存由独立库存中心负责，订单和支付仍由各自公共服务负责。
一、总体技术架构
1.1 商品中心系统架构
#chatgpt-mermaid-_r_je_{font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";font-size:16px;fill:rgb(237, 237, 237);}@keyframes edge-animation-frame{from{stroke-dashoffset:0;}}@keyframes dash{to{stroke-dashoffset:0;}}#chatgpt-mermaid-_r_je_ .edge-animation-slow{stroke-dasharray:9,5!important;stroke-dashoffset:900;animation:dash 50s linear infinite;stroke-linecap:round;}#chatgpt-mermaid-_r_je_ .edge-animation-fast{stroke-dasharray:9,5!important;stroke-dashoffset:900;animation:dash 20s linear infinite;stroke-linecap:round;}#chatgpt-mermaid-_r_je_ .error-icon{fill:rgb(48, 48, 48);}#chatgpt-mermaid-_r_je_ .error-text{fill:rgb(237, 237, 237);stroke:rgb(237, 237, 237);}#chatgpt-mermaid-_r_je_ .edge-thickness-normal{stroke-width:1px;}#chatgpt-mermaid-_r_je_ .edge-thickness-thick{stroke-width:3.5px;}#chatgpt-mermaid-_r_je_ .edge-pattern-solid{stroke-dasharray:0;}#chatgpt-mermaid-_r_je_ .edge-thickness-invisible{stroke-width:0;fill:none;}#chatgpt-mermaid-_r_je_ .edge-pattern-dashed{stroke-dasharray:3;}#chatgpt-mermaid-_r_je_ .edge-pattern-dotted{stroke-dasharray:2;}#chatgpt-mermaid-_r_je_ .marker{fill:rgb(175, 175, 175);stroke:rgb(175, 175, 175);}#chatgpt-mermaid-_r_je_ .marker.cross{stroke:rgb(175, 175, 175);}#chatgpt-mermaid-_r_je_ svg{font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";font-size:16px;}#chatgpt-mermaid-_r_je_ p{margin:0;}#chatgpt-mermaid-_r_je_ .label{font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";color:rgb(237, 237, 237);}#chatgpt-mermaid-_r_je_ .cluster-label text{fill:rgb(237, 237, 237);}#chatgpt-mermaid-_r_je_ .cluster-label span{color:rgb(237, 237, 237);}#chatgpt-mermaid-_r_je_ .cluster-label span p{background-color:transparent;}#chatgpt-mermaid-_r_je_ .label text,#chatgpt-mermaid-_r_je_ span{fill:rgb(237, 237, 237);color:rgb(237, 237, 237);}#chatgpt-mermaid-_r_je_ .node rect,#chatgpt-mermaid-_r_je_ .node circle,#chatgpt-mermaid-_r_je_ .node ellipse,#chatgpt-mermaid-_r_je_ .node polygon,#chatgpt-mermaid-_r_je_ .node path{fill:rgb(9, 23, 44);stroke:rgb(31, 78, 148);stroke-width:1px;}#chatgpt-mermaid-_r_je_ .rough-node .label text,#chatgpt-mermaid-_r_je_ .node .label text,#chatgpt-mermaid-_r_je_ .image-shape .label,#chatgpt-mermaid-_r_je_ .icon-shape .label{text-anchor:middle;}#chatgpt-mermaid-_r_je_ .node .katex path{fill:#000;stroke:#000;stroke-width:1px;}#chatgpt-mermaid-_r_je_ .rough-node .label,#chatgpt-mermaid-_r_je_ .node .label,#chatgpt-mermaid-_r_je_ .image-shape .label,#chatgpt-mermaid-_r_je_ .icon-shape .label{text-align:center;}#chatgpt-mermaid-_r_je_ .node.clickable{cursor:pointer;}#chatgpt-mermaid-_r_je_ .root .anchor path{fill:rgb(175, 175, 175)!important;stroke-width:0;stroke:rgb(175, 175, 175);}#chatgpt-mermaid-_r_je_ .arrowheadPath{fill:rgb(175, 175, 175);}#chatgpt-mermaid-_r_je_ .edgePath .path{stroke:rgb(175, 175, 175);stroke-width:1px;}#chatgpt-mermaid-_r_je_ .flowchart-link{stroke:rgb(175, 175, 175);fill:none;}#chatgpt-mermaid-_r_je_ .edgeLabel{background-color:rgb(0, 0, 0);text-align:center;}#chatgpt-mermaid-_r_je_ .edgeLabel p{background-color:rgb(0, 0, 0);}#chatgpt-mermaid-_r_je_ .edgeLabel rect{opacity:0.5;background-color:rgb(0, 0, 0);fill:rgb(0, 0, 0);}#chatgpt-mermaid-_r_je_ .labelBkg{background-color:rgba(0, 0, 0, 0.5);}#chatgpt-mermaid-_r_je_ .cluster rect{fill:rgb(48, 48, 48);stroke:rgba(255, 255, 255, 0.15);stroke-width:1px;}#chatgpt-mermaid-_r_je_ .cluster text{fill:rgb(237, 237, 237);}#chatgpt-mermaid-_r_je_ .cluster span{color:rgb(237, 237, 237);}#chatgpt-mermaid-_r_je_ div.mermaidTooltip{position:absolute;text-align:center;max-width:200px;padding:2px;font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";font-size:12px;background:rgb(48, 48, 48);border:1px solid rgba(255, 255, 255, 0.15);border-radius:2px;pointer-events:none;z-index:100;}#chatgpt-mermaid-_r_je_ .flowchartTitleText{text-anchor:middle;font-size:18px;fill:rgb(237, 237, 237);}#chatgpt-mermaid-_r_je_ rect.text{fill:none;stroke-width:0;}#chatgpt-mermaid-_r_je_ .icon-shape,#chatgpt-mermaid-_r_je_ .image-shape{background-color:rgb(0, 0, 0);text-align:center;}#chatgpt-mermaid-_r_je_ .icon-shape p,#chatgpt-mermaid-_r_je_ .image-shape p{background-color:rgb(0, 0, 0);padding:2px;}#chatgpt-mermaid-_r_je_ .icon-shape .label rect,#chatgpt-mermaid-_r_je_ .image-shape .label rect{opacity:0.5;background-color:rgb(0, 0, 0);fill:rgb(0, 0, 0);}#chatgpt-mermaid-_r_je_ .label-icon{display:inline-block;height:1em;overflow:visible;vertical-align:-0.125em;}#chatgpt-mermaid-_r_je_ .node .label-icon path{fill:currentColor;stroke:revert;stroke-width:revert;}#chatgpt-mermaid-_r_je_ .node .neo-node{stroke:rgb(31, 78, 148);}#chatgpt-mermaid-_r_je_ [data-look="neo"].node rect,#chatgpt-mermaid-_r_je_ [data-look="neo"].cluster rect,#chatgpt-mermaid-_r_je_ [data-look="neo"].node polygon{stroke:url(#chatgpt-mermaid-_r_je_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_je_ [data-look="neo"].swimlane.cluster rect{filter:none;}#chatgpt-mermaid-_r_je_ [data-look="neo"].node path{stroke:url(#chatgpt-mermaid-_r_je_-gradient);stroke-width:1px;}#chatgpt-mermaid-_r_je_ [data-look="neo"].node .outer-path{filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_je_ [data-look="neo"].node .neo-line path{stroke:rgb(31, 78, 148);filter:none;}#chatgpt-mermaid-_r_je_ [data-look="neo"].node circle{stroke:url(#chatgpt-mermaid-_r_je_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_je_ [data-look="neo"].node circle .state-start{fill:#000000;}#chatgpt-mermaid-_r_je_ [data-look="neo"].icon-shape .icon{fill:url(#chatgpt-mermaid-_r_je_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_je_ [data-look="neo"].icon-shape .icon-neo path{stroke:url(#chatgpt-mermaid-_r_je_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_je_ .node text{font-size:14px;font-weight:600;letter-spacing:normal;fill:rgb(153, 206, 255);}#chatgpt-mermaid-_r_je_ .edgeLabels text{font-size:13px;font-weight:600;letter-spacing:-0.08px;fill:rgb(153, 206, 255);}#chatgpt-mermaid-_r_je_ .node tspan[font-weight="normal"],#chatgpt-mermaid-_r_je_ .edgeLabels tspan[font-weight="normal"]{font-weight:600;}#chatgpt-mermaid-_r_je_ .edgeLabel .label rect{opacity:1;rx:13px;ry:13px;fill:rgb(0, 14, 26);stroke:rgb(26, 62, 95);stroke-width:1px;}#chatgpt-mermaid-_r_je_ .node rect,#chatgpt-mermaid-_r_je_ .node circle,#chatgpt-mermaid-_r_je_ .node ellipse,#chatgpt-mermaid-_r_je_ .node polygon,#chatgpt-mermaid-_r_je_ .node path{fill:rgb(0, 40, 77);stroke:rgba(255, 255, 255, 0.1);stroke-width:1px;}#chatgpt-mermaid-_r_je_ .node rect{rx:16px;ry:16px;}#chatgpt-mermaid-_r_je_ .mermaid-decision .label-container{fill:rgb(0, 14, 26);stroke:rgb(26, 62, 95);stroke-dasharray:2,2;}#chatgpt-mermaid-_r_je_ .edgePaths .flowchart-link{stroke:rgb(175, 175, 175);stroke-width:1px;stroke-linecap:round;stroke-linejoin:round;}#chatgpt-mermaid-_r_je_ .marker{fill:rgb(175, 175, 175);stroke:rgb(175, 175, 175);}#chatgpt-mermaid-_r_je_ :root{--mermaid-font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";}外部公共服务数据层Product Center统一接入层接入层领域模块库存中心订单中心搜索服务消息中间件PostgreSQLRedisObject StorageOutbox Event商品管理SKU 管理类目与属性定价引擎商品发布渠道授权REST APIApplication ServiceInfrastructure AdapterAPI GatewayIAM / Tenant / App商品管理后台业务应用 / 小程序 / APP外部合作系统Agent 应用





首期建议采用一个商品中心部署单元，内部按领域模块组织。这样可以减少早期服务治理、网络调用和部署成本，同时保留未来将定价能力独立拆分的空间。
1.2 技术组件选型
技术领域	选型	用途
开发语言	Java 21	核心业务
应用框架	Spring Boot 3.x	API 与应用容器
数据库	PostgreSQL 16+	商品及定价数据
数据访问	Spring JDBC / jOOQ 或 MyBatis	持久化适配
缓存	Redis	商品查询及价格缓存
对象存储	S3 兼容对象存储	图片、视频、说明书
消息机制	Outbox + MQ Adapter	领域事件
API 规范	OpenAPI 3.0	接口契约
容器	Docker	首期部署
编排	Kubernetes	后续集群化
监控	Prometheus + Grafana + OpenTelemetry	指标与链路监控
建议首期不要为了商品中心单独引入 Elasticsearch。如果商品量和搜索复杂度尚不高，可以先使用 PostgreSQL 查询及索引；当需要复杂全文搜索、分词、相关性排序或大规模筛选时，再引入独立搜索服务。
二、数据库详细设计
2.1 数据模型分层
数据库按六个领域组织：
数据域	核心实体	说明
商品主数据	product、product_sku	SPU 和 SKU
类目属性	product_category、attribute_definition	类目及属性定义
SKU 规格	sku_spec_value	SKU 规格值
媒体资源	product_media	商品图片及附件
定价	price_list、product_price、price_rule、price_rule_tier	价格表和规则
发布授权	product_publish_record、product_channel_grant	发布及渠道授权
平台治理	product_audit_log、idempotency_record、outbox_event	审计、幂等和事件
库存表不属于本数据库。商品中心只保留必要的库存展示信息时，也必须明确标注为外部查询结果或缓存投影，不能将其作为库存事实来源。
2.2 核心数据关系
#chatgpt-mermaid-_r_jf_{font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";font-size:16px;fill:rgb(237, 237, 237);}@keyframes edge-animation-frame{from{stroke-dashoffset:0;}}@keyframes dash{to{stroke-dashoffset:0;}}#chatgpt-mermaid-_r_jf_ .edge-animation-slow{stroke-dasharray:9,5!important;stroke-dashoffset:900;animation:dash 50s linear infinite;stroke-linecap:round;}#chatgpt-mermaid-_r_jf_ .edge-animation-fast{stroke-dasharray:9,5!important;stroke-dashoffset:900;animation:dash 20s linear infinite;stroke-linecap:round;}#chatgpt-mermaid-_r_jf_ .error-icon{fill:rgb(48, 48, 48);}#chatgpt-mermaid-_r_jf_ .error-text{fill:rgb(237, 237, 237);stroke:rgb(237, 237, 237);}#chatgpt-mermaid-_r_jf_ .edge-thickness-normal{stroke-width:1px;}#chatgpt-mermaid-_r_jf_ .edge-thickness-thick{stroke-width:3.5px;}#chatgpt-mermaid-_r_jf_ .edge-pattern-solid{stroke-dasharray:0;}#chatgpt-mermaid-_r_jf_ .edge-thickness-invisible{stroke-width:0;fill:none;}#chatgpt-mermaid-_r_jf_ .edge-pattern-dashed{stroke-dasharray:3;}#chatgpt-mermaid-_r_jf_ .edge-pattern-dotted{stroke-dasharray:2;}#chatgpt-mermaid-_r_jf_ .marker{fill:rgb(175, 175, 175);stroke:rgb(175, 175, 175);}#chatgpt-mermaid-_r_jf_ .marker.cross{stroke:rgb(175, 175, 175);}#chatgpt-mermaid-_r_jf_ svg{font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";font-size:16px;}#chatgpt-mermaid-_r_jf_ p{margin:0;}#chatgpt-mermaid-_r_jf_ .entityBox{fill:rgb(9, 23, 44);stroke:rgb(31, 78, 148);}#chatgpt-mermaid-_r_jf_ .relationshipLabelBox{fill:rgb(48, 48, 48);opacity:0.7;background-color:rgb(48, 48, 48);}#chatgpt-mermaid-_r_jf_ .relationshipLabelBox rect{opacity:0.5;}#chatgpt-mermaid-_r_jf_ .labelBkg{background-color:rgba(48, 48, 48, 0.5);}#chatgpt-mermaid-_r_jf_ .edgeLabel{background-color:rgb(0, 0, 0);}#chatgpt-mermaid-_r_jf_ .edgeLabel .label rect{fill:rgb(0, 0, 0);}#chatgpt-mermaid-_r_jf_ .edgeLabel .label text{fill:rgb(237, 237, 237);}#chatgpt-mermaid-_r_jf_ .edgeLabel .label{fill:rgb(31, 78, 148);font-size:14px;}#chatgpt-mermaid-_r_jf_ .label{font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";color:rgb(237, 237, 237);}#chatgpt-mermaid-_r_jf_ .edge-pattern-dashed{stroke-dasharray:8,8;}#chatgpt-mermaid-_r_jf_ .node rect,#chatgpt-mermaid-_r_jf_ .node circle,#chatgpt-mermaid-_r_jf_ .node ellipse,#chatgpt-mermaid-_r_jf_ .node polygon{fill:rgb(9, 23, 44);stroke:rgb(31, 78, 148);stroke-width:1px;}#chatgpt-mermaid-_r_jf_ .relationshipLine{stroke:rgb(175, 175, 175);stroke-width:1px;fill:none;}#chatgpt-mermaid-_r_jf_ .marker{fill:none!important;stroke:rgb(175, 175, 175)!important;stroke-width:1;}#chatgpt-mermaid-_r_jf_ [data-look=neo].labelBkg{background-color:rgba(48, 48, 48, 0.5);}#chatgpt-mermaid-_r_jf_ .node .neo-node{stroke:rgb(31, 78, 148);}#chatgpt-mermaid-_r_jf_ [data-look="neo"].node rect,#chatgpt-mermaid-_r_jf_ [data-look="neo"].cluster rect,#chatgpt-mermaid-_r_jf_ [data-look="neo"].node polygon{stroke:url(#chatgpt-mermaid-_r_jf_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_jf_ [data-look="neo"].swimlane.cluster rect{filter:none;}#chatgpt-mermaid-_r_jf_ [data-look="neo"].node path{stroke:url(#chatgpt-mermaid-_r_jf_-gradient);stroke-width:1px;}#chatgpt-mermaid-_r_jf_ [data-look="neo"].node .outer-path{filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_jf_ [data-look="neo"].node .neo-line path{stroke:rgb(31, 78, 148);filter:none;}#chatgpt-mermaid-_r_jf_ [data-look="neo"].node circle{stroke:url(#chatgpt-mermaid-_r_jf_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_jf_ [data-look="neo"].node circle .state-start{fill:#000000;}#chatgpt-mermaid-_r_jf_ [data-look="neo"].icon-shape .icon{fill:url(#chatgpt-mermaid-_r_jf_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_jf_ [data-look="neo"].icon-shape .icon-neo path{stroke:url(#chatgpt-mermaid-_r_jf_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_jf_ :root{--mermaid-font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";}PRODUCT_CATEGORYPRODUCTPRODUCT_SKUPRODUCT_ATTRIBUTE_VALUEATTRIBUTE_DEFINITIONSKU_SPEC_VALUEPRODUCT_MEDIAPRODUCT_PUBLISH_RECORDPRODUCT_CHANNEL_GRANTPRICE_LISTPRODUCT_PRICEPRICE_RULEPRICE_RULE_TIERPRODUCT_AUDIT_LOGcontainshashasdefineshasdefinesownspublishesgrantscontainspriced_byapplieshasaudited





2.3 数据库设计约定
所有核心业务表统一遵循：
- 主键使用 UUIDv7，由应用生成。
- 所有租户数据显式设置 tenant_id。
- app_id 用于区分业务应用及授权范围，不能简单作为所有商品的归属字段。
- 金额采用 BIGINT，保存最小货币单位。
- 币种采用 ISO 4217 代码。
- 时间采用 TIMESTAMPTZ，应用层统一使用 UTC。
- 更新操作使用 version 做乐观锁控制。
- 关键业务数据不做物理删除，采用状态变更和审计记录。
- 所有跨服务关联只保存业务 ID，不创建跨服务数据库外键。
2.4 PostgreSQL DDL
以下为 V2.0 首期核心数据库结构。DDL 中采用 UUID 类型，UUIDv7 由 Java 应用层生成，不依赖 PostgreSQL 特定版本的 UUIDv7 生成函数。
A. 类目与商品主数据

CREATE EXTENSION IF NOT EXISTS pgcrypto;

CREATE TABLE product_category (
    id              UUID PRIMARY KEY,
    tenant_id       UUID NOT NULL,
    parent_id       UUID,
    category_code   VARCHAR(64) NOT NULL,
    category_name   VARCHAR(128) NOT NULL,
    category_path   VARCHAR(1024),
    sort_order      INTEGER NOT NULL DEFAULT 0,
    status          VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    version         BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_category_code
        UNIQUE (tenant_id, category_code),
    CONSTRAINT ck_category_status
        CHECK (status IN ('ACTIVE', 'DISABLED'))
);

CREATE INDEX idx_category_parent
    ON product_category (tenant_id, parent_id);

CREATE TABLE product (
    id              UUID PRIMARY KEY,
    tenant_id       UUID NOT NULL,
    product_code    VARCHAR(64) NOT NULL,
    product_name    VARCHAR(256) NOT NULL,
    product_type    VARCHAR(32) NOT NULL,
    category_id     UUID NOT NULL,
    brand_name      VARCHAR(128),
    description     TEXT,
    lifecycle_state VARCHAR(32) NOT NULL DEFAULT 'DRAFT',
    current_version BIGINT NOT NULL DEFAULT 1,
    created_by      UUID NOT NULL,
    updated_by      UUID NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    version         BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_product_code
        UNIQUE (tenant_id, product_code),
    CONSTRAINT ck_product_type
        CHECK (product_type IN (
            'PHYSICAL', 'VIRTUAL', 'SERVICE',
            'SOFTWARE', 'ENERGY_SERVICE'
        )),
    CONSTRAINT ck_product_state
        CHECK (lifecycle_state IN (
            'DRAFT', 'PENDING_REVIEW', 'APPROVED',
            'REJECTED', 'PUBLISHED', 'OFF_SHELF', 'ARCHIVED'
        ))
);

CREATE INDEX idx_product_category
    ON product (tenant_id, category_id);

CREATE INDEX idx_product_state
    ON product (tenant_id, lifecycle_state);

CREATE TABLE product_sku (
    id              UUID PRIMARY KEY,
    tenant_id       UUID NOT NULL,
    product_id      UUID NOT NULL,
    sku_code        VARCHAR(64) NOT NULL,
    sku_name        VARCHAR(256) NOT NULL,
    barcode         VARCHAR(128),
    product_type    VARCHAR(32) NOT NULL,
    status          VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    weight_gram     BIGINT,
    volume_mm3      BIGINT,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    version         BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT fk_sku_product
        FOREIGN KEY (product_id) REFERENCES product(id),
    CONSTRAINT uq_sku_code
        UNIQUE (tenant_id, sku_code),
    CONSTRAINT ck_sku_status
        CHECK (status IN ('ACTIVE', 'DISABLED'))
);

CREATE INDEX idx_sku_product
    ON product_sku (tenant_id, product_id);



注意：上述 product_id 外键仅在商品中心内部使用。跨租户引用校验仍需在应用服务中执行，后续可以进一步采用复合唯一键和复合外键强化数据库层约束。
B. 属性与 SKU 规格

CREATE TABLE attribute_definition (
    id              UUID PRIMARY KEY,
    tenant_id       UUID NOT NULL,
    attribute_code  VARCHAR(64) NOT NULL,
    attribute_name  VARCHAR(128) NOT NULL,
    value_type      VARCHAR(20) NOT NULL,
    scope           VARCHAR(20) NOT NULL,
    is_required     BOOLEAN NOT NULL DEFAULT FALSE,
    options_json    JSONB NOT NULL DEFAULT '{}'::jsonb,
    status          VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_attribute_code
        UNIQUE (tenant_id, attribute_code),
    CONSTRAINT ck_attribute_type
        CHECK (value_type IN (
            'STRING', 'NUMBER', 'BOOLEAN',
            'DATE', 'ENUM', 'JSON'
        )),
    CONSTRAINT ck_attribute_scope
        CHECK (scope IN ('PRODUCT', 'SKU'))
);

CREATE TABLE product_attribute_value (
    id              UUID PRIMARY KEY,
    tenant_id       UUID NOT NULL,
    product_id      UUID NOT NULL REFERENCES product(id),
    attribute_id    UUID NOT NULL
                    REFERENCES attribute_definition(id),
    value_json      JSONB NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_product_attribute
        UNIQUE (tenant_id, product_id, attribute_id)
);

CREATE TABLE sku_spec_value (
    id              UUID PRIMARY KEY,
    tenant_id       UUID NOT NULL,
    sku_id          UUID NOT NULL REFERENCES product_sku(id),
    attribute_id    UUID NOT NULL
                    REFERENCES attribute_definition(id),
    value_json      JSONB NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_sku_spec
        UNIQUE (tenant_id, sku_id, attribute_id)
);



设计要求：
- 属性定义和属性值分离。
- 属性定义必须明确数据类型和作用范围。
- ENUM 类型必须校验选项集合。
- SKU 规格属性应当参与 SKU 唯一性校验。
- 关键查询属性应建立表达式索引或标准化字段，避免所有查询都依赖 JSONB 全表扫描。
C. 商品媒体

CREATE TABLE product_media (
    id              UUID PRIMARY KEY,
    tenant_id       UUID NOT NULL,
    product_id      UUID NOT NULL REFERENCES product(id),
    sku_id          UUID REFERENCES product_sku(id),
    media_type      VARCHAR(20) NOT NULL,
    storage_key     VARCHAR(1024) NOT NULL,
    file_name       VARCHAR(256),
    content_type    VARCHAR(128),
    file_size       BIGINT,
    sort_order      INTEGER NOT NULL DEFAULT 0,
    is_primary      BOOLEAN NOT NULL DEFAULT FALSE,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ck_media_type
        CHECK (media_type IN (
            'IMAGE', 'VIDEO', 'DOCUMENT', 'OTHER'
        ))
);

CREATE INDEX idx_product_media
    ON product_media (tenant_id, product_id, sort_order);



媒体文件实际内容存储在对象存储中，数据库只存储对象 Key、文件元信息及关联关系。不能把临时访问 URL 当作永久文件标识。
D. 价格表与价格数据
价格表用于定义价格适用范围，价格数据保存明确的 SKU 价格，规则引擎负责计算条件价格。

CREATE TABLE price_list (
    id              UUID PRIMARY KEY,
    tenant_id       UUID NOT NULL,
    price_list_code VARCHAR(64) NOT NULL,
    price_list_name VARCHAR(128) NOT NULL,
    currency        CHAR(3) NOT NULL,
    region_code     VARCHAR(32),
    channel_code    VARCHAR(64),
    status          VARCHAR(20) NOT NULL DEFAULT 'DRAFT',
    version         BIGINT NOT NULL DEFAULT 1,
    effective_from  TIMESTAMPTZ,
    effective_to    TIMESTAMPTZ,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_price_list
        UNIQUE (tenant_id, price_list_code),
    CONSTRAINT ck_price_list_status
        CHECK (status IN ('DRAFT', 'PUBLISHED', 'DISABLED')),
    CONSTRAINT ck_price_list_period
        CHECK (
            effective_to IS NULL
            OR effective_from IS NULL
            OR effective_to > effective_from
        )
);

CREATE TABLE product_price (
    id              UUID PRIMARY KEY,
    tenant_id       UUID NOT NULL,
    price_list_id   UUID NOT NULL REFERENCES price_list(id),
    sku_id          UUID NOT NULL REFERENCES product_sku(id),
    currency        CHAR(3) NOT NULL,
    unit_price      BIGINT NOT NULL,
    price_type      VARCHAR(32) NOT NULL DEFAULT 'BASE',
    effective_from  TIMESTAMPTZ NOT NULL,
    effective_to    TIMESTAMPTZ,
    status          VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ck_product_price_amount
        CHECK (unit_price >= 0),
    CONSTRAINT ck_product_price_type
        CHECK (price_type IN ('BASE', 'FIXED', 'CONTRACT')),
    CONSTRAINT ck_product_price_period
        CHECK (effective_to IS NULL OR effective_to > effective_from)
);

CREATE INDEX idx_product_price_lookup
    ON product_price (
        tenant_id, price_list_id, sku_id,
        currency, status, effective_from
    );



价格表发布后，应冻结其规则版本及关联价格数据。建议后续进一步采用 price_list_version 作为独立版本实体，而不是直接覆盖价格表当前版本。
E. 定价规则与阶梯价格
规则条件和计算动作分离，避免把规则表达式与 Java 代码耦合。

CREATE TABLE price_rule (
    id              UUID PRIMARY KEY,
    tenant_id       UUID NOT NULL,
    price_list_id   UUID NOT NULL REFERENCES price_list(id),
    rule_code       VARCHAR(64) NOT NULL,
    rule_name       VARCHAR(128) NOT NULL,
    priority        INTEGER NOT NULL DEFAULT 100,
    specificity     INTEGER NOT NULL DEFAULT 0,
    condition_json  JSONB NOT NULL,
    action_json     JSONB NOT NULL,
    status          VARCHAR(20) NOT NULL DEFAULT 'DRAFT',
    version         BIGINT NOT NULL DEFAULT 1,
    effective_from  TIMESTAMPTZ NOT NULL,
    effective_to    TIMESTAMPTZ,
    published_at    TIMESTAMPTZ,
    created_by      UUID NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_price_rule_code
        UNIQUE (tenant_id, rule_code),
    CONSTRAINT ck_price_rule_status
        CHECK (status IN ('DRAFT', 'PUBLISHED', 'DISABLED')),
    CONSTRAINT ck_price_rule_period
        CHECK (effective_to IS NULL OR effective_to > effective_from)
);

CREATE INDEX idx_price_rule_match
    ON price_rule (
        tenant_id, price_list_id,
        status, priority, specificity
    );

CREATE TABLE price_rule_tier (
    id              UUID PRIMARY KEY,
    tenant_id       UUID NOT NULL,
    price_rule_id   UUID NOT NULL REFERENCES price_rule(id),
    min_quantity    BIGINT NOT NULL,
    max_quantity    BIGINT,
    calculation_type VARCHAR(20) NOT NULL,
    calculation_value BIGINT NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ck_tier_quantity
        CHECK (
            min_quantity > 0
            AND (max_quantity IS NULL OR max_quantity >= min_quantity)
        ),
    CONSTRAINT ck_tier_calculation
        CHECK (calculation_type IN (
            'FIXED_PRICE', 'DISCOUNT_BPS', 'UNIT_DISCOUNT'
        ))
);

CREATE INDEX idx_price_rule_tier
    ON price_rule_tier (price_rule_id, min_quantity);



规则 JSON 示例：
{
  "all": [
    {"field": "region", "operator": "EQ", "value": "DE"},
    {"field": "channel", "operator": "EQ", "value": "B2B"},
    {"field": "customerTier", "operator": "EQ", "value": "VIP"}
  ]
}


动作 JSON 示例：
{
  "type": "DISCOUNT_BPS",
  "value": 1000,
  "base": "BASE_PRICE"
}


代表在符合条件时，按基础价格打九折。

定价引擎的安全约束：
- 不允许执行任意 SQL、JavaScript 或 SpEL 表达式。
- 条件字段必须来自白名单。
- 运算符必须来自白名单。
- 规则必须经过语法校验和业务校验。
- 折扣范围、金额范围必须校验。
- 阶梯区间不能出现重叠。
- 相同优先级、相同具体度且匹配范围重叠的规则必须阻止发布。
- 价格规则必须保留发布版本和历史记录。
F. 商品发布与渠道授权

CREATE TABLE product_publish_record (
    id              UUID PRIMARY KEY,
    tenant_id       UUID NOT NULL,
    product_id      UUID NOT NULL REFERENCES product(id),
    app_id          UUID NOT NULL,
    channel_code    VARCHAR(64) NOT NULL,
    product_version BIGINT NOT NULL,
    publish_status  VARCHAR(20) NOT NULL,
    published_at    TIMESTAMPTZ,
    off_shelf_at    TIMESTAMPTZ,
    operator_id     UUID NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ck_publish_status
        CHECK (publish_status IN (
            'PUBLISHED', 'OFF_SHELF', 'FAILED'
        ))
);

CREATE INDEX idx_publish_product
    ON product_publish_record (
        tenant_id, product_id, app_id, channel_code
    );

CREATE TABLE product_channel_grant (
    id              UUID PRIMARY KEY,
    tenant_id       UUID NOT NULL,
    product_id      UUID NOT NULL REFERENCES product(id),
    target_tenant_id UUID NOT NULL,
    target_app_id   UUID,
    channel_code    VARCHAR(64),
    permission_type VARCHAR(20) NOT NULL DEFAULT 'READ',
    status          VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    effective_from  TIMESTAMPTZ,
    effective_to    TIMESTAMPTZ,
    created_by      UUID NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ck_grant_permission
        CHECK (permission_type IN ('READ', 'SELL', 'MANAGE')),
    CONSTRAINT ck_grant_status
        CHECK (status IN ('ACTIVE', 'REVOKED'))
);

CREATE INDEX idx_product_grant_lookup
    ON product_channel_grant (
        tenant_id, target_tenant_id, target_app_id,
        channel_code, status
    );



渠道授权需要明确授权主体、目标租户、目标应用、渠道、权限类型和有效期。不能仅凭知道商品 ID 就允许跨租户读取。
G. 审计、幂等和事件表

CREATE TABLE product_audit_log (
    id              UUID PRIMARY KEY,
    tenant_id       UUID NOT NULL,
    aggregate_type  VARCHAR(32) NOT NULL,
    aggregate_id    UUID NOT NULL,
    action          VARCHAR(64) NOT NULL,
    operator_id     UUID NOT NULL,
    before_data     JSONB,
    after_data      JSONB,
    trace_id        VARCHAR(128),
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_product_audit
    ON product_audit_log (
        tenant_id, aggregate_type, aggregate_id, created_at DESC
    );

CREATE TABLE idempotency_record (
    id              UUID PRIMARY KEY,
    tenant_id       UUID NOT NULL,
    app_id          UUID NOT NULL,
    idempotency_key VARCHAR(128) NOT NULL,
    request_hash    VARCHAR(128) NOT NULL,
    response_status INTEGER,
    response_body   JSONB,
    status          VARCHAR(20) NOT NULL DEFAULT 'PROCESSING',
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    expires_at      TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_idempotency
        UNIQUE (tenant_id, app_id, idempotency_key),
    CONSTRAINT ck_idempotency_status
        CHECK (status IN ('PROCESSING', 'COMPLETED', 'FAILED'))
);

CREATE TABLE outbox_event (
    id              UUID PRIMARY KEY,
    tenant_id       UUID NOT NULL,
    aggregate_type  VARCHAR(64) NOT NULL,
    aggregate_id    UUID NOT NULL,
    aggregate_version BIGINT NOT NULL,
    event_type      VARCHAR(128) NOT NULL,
    payload         JSONB NOT NULL,
    occurred_at     TIMESTAMPTZ NOT NULL,
    published_at    TIMESTAMPTZ,
    retry_count     INTEGER NOT NULL DEFAULT 0,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_outbox_pending
    ON outbox_event (created_at)
    WHERE published_at IS NULL;



以上是核心表的首版结构。正式执行迁移前还需要补充以下数据库约束：
1. 对所有内部外键补充租户一致性约束，避免跨租户关联。
2. 对价格规则版本增加独立版本实体，防止发布后原地覆盖。
3. 对阶梯价格增加区间重叠校验。
4. 对发布记录增加同一商品、应用、渠道的有效发布唯一性约束。
5. 对审计和事件表设计归档策略。
6. 根据实际查询模式建立 RLS 或统一数据访问层隔离策略，不能仅依赖前端传入 tenant_id。
三、关键业务流程详细设计
3.1 商品创建与发布
#chatgpt-mermaid-_r_kt_{font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";font-size:16px;fill:rgb(237, 237, 237);}@keyframes edge-animation-frame{from{stroke-dashoffset:0;}}@keyframes dash{to{stroke-dashoffset:0;}}#chatgpt-mermaid-_r_kt_ .edge-animation-slow{stroke-dasharray:9,5!important;stroke-dashoffset:900;animation:dash 50s linear infinite;stroke-linecap:round;}#chatgpt-mermaid-_r_kt_ .edge-animation-fast{stroke-dasharray:9,5!important;stroke-dashoffset:900;animation:dash 20s linear infinite;stroke-linecap:round;}#chatgpt-mermaid-_r_kt_ .error-icon{fill:rgb(48, 48, 48);}#chatgpt-mermaid-_r_kt_ .error-text{fill:rgb(237, 237, 237);stroke:rgb(237, 237, 237);}#chatgpt-mermaid-_r_kt_ .edge-thickness-normal{stroke-width:1px;}#chatgpt-mermaid-_r_kt_ .edge-thickness-thick{stroke-width:3.5px;}#chatgpt-mermaid-_r_kt_ .edge-pattern-solid{stroke-dasharray:0;}#chatgpt-mermaid-_r_kt_ .edge-thickness-invisible{stroke-width:0;fill:none;}#chatgpt-mermaid-_r_kt_ .edge-pattern-dashed{stroke-dasharray:3;}#chatgpt-mermaid-_r_kt_ .edge-pattern-dotted{stroke-dasharray:2;}#chatgpt-mermaid-_r_kt_ .marker{fill:rgb(175, 175, 175);stroke:rgb(175, 175, 175);}#chatgpt-mermaid-_r_kt_ .marker.cross{stroke:rgb(175, 175, 175);}#chatgpt-mermaid-_r_kt_ svg{font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";font-size:16px;}#chatgpt-mermaid-_r_kt_ p{margin:0;}#chatgpt-mermaid-_r_kt_ .label{font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";color:rgb(237, 237, 237);}#chatgpt-mermaid-_r_kt_ .cluster-label text{fill:rgb(237, 237, 237);}#chatgpt-mermaid-_r_kt_ .cluster-label span{color:rgb(237, 237, 237);}#chatgpt-mermaid-_r_kt_ .cluster-label span p{background-color:transparent;}#chatgpt-mermaid-_r_kt_ .label text,#chatgpt-mermaid-_r_kt_ span{fill:rgb(237, 237, 237);color:rgb(237, 237, 237);}#chatgpt-mermaid-_r_kt_ .node rect,#chatgpt-mermaid-_r_kt_ .node circle,#chatgpt-mermaid-_r_kt_ .node ellipse,#chatgpt-mermaid-_r_kt_ .node polygon,#chatgpt-mermaid-_r_kt_ .node path{fill:rgb(9, 23, 44);stroke:rgb(31, 78, 148);stroke-width:1px;}#chatgpt-mermaid-_r_kt_ .rough-node .label text,#chatgpt-mermaid-_r_kt_ .node .label text,#chatgpt-mermaid-_r_kt_ .image-shape .label,#chatgpt-mermaid-_r_kt_ .icon-shape .label{text-anchor:middle;}#chatgpt-mermaid-_r_kt_ .node .katex path{fill:#000;stroke:#000;stroke-width:1px;}#chatgpt-mermaid-_r_kt_ .rough-node .label,#chatgpt-mermaid-_r_kt_ .node .label,#chatgpt-mermaid-_r_kt_ .image-shape .label,#chatgpt-mermaid-_r_kt_ .icon-shape .label{text-align:center;}#chatgpt-mermaid-_r_kt_ .node.clickable{cursor:pointer;}#chatgpt-mermaid-_r_kt_ .root .anchor path{fill:rgb(175, 175, 175)!important;stroke-width:0;stroke:rgb(175, 175, 175);}#chatgpt-mermaid-_r_kt_ .arrowheadPath{fill:rgb(175, 175, 175);}#chatgpt-mermaid-_r_kt_ .edgePath .path{stroke:rgb(175, 175, 175);stroke-width:1px;}#chatgpt-mermaid-_r_kt_ .flowchart-link{stroke:rgb(175, 175, 175);fill:none;}#chatgpt-mermaid-_r_kt_ .edgeLabel{background-color:rgb(0, 0, 0);text-align:center;}#chatgpt-mermaid-_r_kt_ .edgeLabel p{background-color:rgb(0, 0, 0);}#chatgpt-mermaid-_r_kt_ .edgeLabel rect{opacity:0.5;background-color:rgb(0, 0, 0);fill:rgb(0, 0, 0);}#chatgpt-mermaid-_r_kt_ .labelBkg{background-color:rgba(0, 0, 0, 0.5);}#chatgpt-mermaid-_r_kt_ .cluster rect{fill:rgb(48, 48, 48);stroke:rgba(255, 255, 255, 0.15);stroke-width:1px;}#chatgpt-mermaid-_r_kt_ .cluster text{fill:rgb(237, 237, 237);}#chatgpt-mermaid-_r_kt_ .cluster span{color:rgb(237, 237, 237);}#chatgpt-mermaid-_r_kt_ div.mermaidTooltip{position:absolute;text-align:center;max-width:200px;padding:2px;font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";font-size:12px;background:rgb(48, 48, 48);border:1px solid rgba(255, 255, 255, 0.15);border-radius:2px;pointer-events:none;z-index:100;}#chatgpt-mermaid-_r_kt_ .flowchartTitleText{text-anchor:middle;font-size:18px;fill:rgb(237, 237, 237);}#chatgpt-mermaid-_r_kt_ rect.text{fill:none;stroke-width:0;}#chatgpt-mermaid-_r_kt_ .icon-shape,#chatgpt-mermaid-_r_kt_ .image-shape{background-color:rgb(0, 0, 0);text-align:center;}#chatgpt-mermaid-_r_kt_ .icon-shape p,#chatgpt-mermaid-_r_kt_ .image-shape p{background-color:rgb(0, 0, 0);padding:2px;}#chatgpt-mermaid-_r_kt_ .icon-shape .label rect,#chatgpt-mermaid-_r_kt_ .image-shape .label rect{opacity:0.5;background-color:rgb(0, 0, 0);fill:rgb(0, 0, 0);}#chatgpt-mermaid-_r_kt_ .label-icon{display:inline-block;height:1em;overflow:visible;vertical-align:-0.125em;}#chatgpt-mermaid-_r_kt_ .node .label-icon path{fill:currentColor;stroke:revert;stroke-width:revert;}#chatgpt-mermaid-_r_kt_ .node .neo-node{stroke:rgb(31, 78, 148);}#chatgpt-mermaid-_r_kt_ [data-look="neo"].node rect,#chatgpt-mermaid-_r_kt_ [data-look="neo"].cluster rect,#chatgpt-mermaid-_r_kt_ [data-look="neo"].node polygon{stroke:url(#chatgpt-mermaid-_r_kt_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_kt_ [data-look="neo"].swimlane.cluster rect{filter:none;}#chatgpt-mermaid-_r_kt_ [data-look="neo"].node path{stroke:url(#chatgpt-mermaid-_r_kt_-gradient);stroke-width:1px;}#chatgpt-mermaid-_r_kt_ [data-look="neo"].node .outer-path{filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_kt_ [data-look="neo"].node .neo-line path{stroke:rgb(31, 78, 148);filter:none;}#chatgpt-mermaid-_r_kt_ [data-look="neo"].node circle{stroke:url(#chatgpt-mermaid-_r_kt_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_kt_ [data-look="neo"].node circle .state-start{fill:#000000;}#chatgpt-mermaid-_r_kt_ [data-look="neo"].icon-shape .icon{fill:url(#chatgpt-mermaid-_r_kt_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_kt_ [data-look="neo"].icon-shape .icon-neo path{stroke:url(#chatgpt-mermaid-_r_kt_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_kt_ .node text{font-size:14px;font-weight:600;letter-spacing:normal;fill:rgb(153, 206, 255);}#chatgpt-mermaid-_r_kt_ .edgeLabels text{font-size:13px;font-weight:600;letter-spacing:-0.08px;fill:rgb(153, 206, 255);}#chatgpt-mermaid-_r_kt_ .node tspan[font-weight="normal"],#chatgpt-mermaid-_r_kt_ .edgeLabels tspan[font-weight="normal"]{font-weight:600;}#chatgpt-mermaid-_r_kt_ .edgeLabel .label rect{opacity:1;rx:13px;ry:13px;fill:rgb(0, 14, 26);stroke:rgb(26, 62, 95);stroke-width:1px;}#chatgpt-mermaid-_r_kt_ .node rect,#chatgpt-mermaid-_r_kt_ .node circle,#chatgpt-mermaid-_r_kt_ .node ellipse,#chatgpt-mermaid-_r_kt_ .node polygon,#chatgpt-mermaid-_r_kt_ .node path{fill:rgb(0, 40, 77);stroke:rgba(255, 255, 255, 0.1);stroke-width:1px;}#chatgpt-mermaid-_r_kt_ .node rect{rx:16px;ry:16px;}#chatgpt-mermaid-_r_kt_ .mermaid-decision .label-container{fill:rgb(0, 14, 26);stroke:rgb(26, 62, 95);stroke-dasharray:2,2;}#chatgpt-mermaid-_r_kt_ .edgePaths .flowchart-link{stroke:rgb(175, 175, 175);stroke-width:1px;stroke-linecap:round;stroke-linejoin:round;}#chatgpt-mermaid-_r_kt_ .marker{fill:rgb(175, 175, 175);stroke:rgb(175, 175, 175);}#chatgpt-mermaid-_r_kt_ :root{--mermaid-font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";}运营人员创建商品填写商品基本信息配置类目和属性创建至少一个SKU配置商品媒体保存草稿提交审核审核是否通过驳回并填写原因进入已审核状态选择目标应用及渠道发布校验校验是否通过返回校验错误生成发布版本写入Outbox事件商品正式发布否是否是





发布校验至少包括：
- 商品状态符合发布条件。
- 商品具有有效 SKU。
- 必填属性完整。
- 商品媒体满足类型要求。
- SKU 规格组合不存在重复。
- 目标渠道授权有效。
- 商品对应的价格配置符合该业务场景的发布要求。
- 商品版本没有被其他操作覆盖。
商品发布和价格规则发布是两个独立动作。商品发布不意味着定价规则自动发布。
3.2 复杂定价计算
#chatgpt-mermaid-_r_ku_{font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";font-size:16px;fill:rgb(237, 237, 237);}@keyframes edge-animation-frame{from{stroke-dashoffset:0;}}@keyframes dash{to{stroke-dashoffset:0;}}#chatgpt-mermaid-_r_ku_ .edge-animation-slow{stroke-dasharray:9,5!important;stroke-dashoffset:900;animation:dash 50s linear infinite;stroke-linecap:round;}#chatgpt-mermaid-_r_ku_ .edge-animation-fast{stroke-dasharray:9,5!important;stroke-dashoffset:900;animation:dash 20s linear infinite;stroke-linecap:round;}#chatgpt-mermaid-_r_ku_ .error-icon{fill:rgb(48, 48, 48);}#chatgpt-mermaid-_r_ku_ .error-text{fill:rgb(237, 237, 237);stroke:rgb(237, 237, 237);}#chatgpt-mermaid-_r_ku_ .edge-thickness-normal{stroke-width:1px;}#chatgpt-mermaid-_r_ku_ .edge-thickness-thick{stroke-width:3.5px;}#chatgpt-mermaid-_r_ku_ .edge-pattern-solid{stroke-dasharray:0;}#chatgpt-mermaid-_r_ku_ .edge-thickness-invisible{stroke-width:0;fill:none;}#chatgpt-mermaid-_r_ku_ .edge-pattern-dashed{stroke-dasharray:3;}#chatgpt-mermaid-_r_ku_ .edge-pattern-dotted{stroke-dasharray:2;}#chatgpt-mermaid-_r_ku_ .marker{fill:rgb(175, 175, 175);stroke:rgb(175, 175, 175);}#chatgpt-mermaid-_r_ku_ .marker.cross{stroke:rgb(175, 175, 175);}#chatgpt-mermaid-_r_ku_ svg{font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";font-size:16px;}#chatgpt-mermaid-_r_ku_ p{margin:0;}#chatgpt-mermaid-_r_ku_ .label{font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";color:rgb(237, 237, 237);}#chatgpt-mermaid-_r_ku_ .cluster-label text{fill:rgb(237, 237, 237);}#chatgpt-mermaid-_r_ku_ .cluster-label span{color:rgb(237, 237, 237);}#chatgpt-mermaid-_r_ku_ .cluster-label span p{background-color:transparent;}#chatgpt-mermaid-_r_ku_ .label text,#chatgpt-mermaid-_r_ku_ span{fill:rgb(237, 237, 237);color:rgb(237, 237, 237);}#chatgpt-mermaid-_r_ku_ .node rect,#chatgpt-mermaid-_r_ku_ .node circle,#chatgpt-mermaid-_r_ku_ .node ellipse,#chatgpt-mermaid-_r_ku_ .node polygon,#chatgpt-mermaid-_r_ku_ .node path{fill:rgb(9, 23, 44);stroke:rgb(31, 78, 148);stroke-width:1px;}#chatgpt-mermaid-_r_ku_ .rough-node .label text,#chatgpt-mermaid-_r_ku_ .node .label text,#chatgpt-mermaid-_r_ku_ .image-shape .label,#chatgpt-mermaid-_r_ku_ .icon-shape .label{text-anchor:middle;}#chatgpt-mermaid-_r_ku_ .node .katex path{fill:#000;stroke:#000;stroke-width:1px;}#chatgpt-mermaid-_r_ku_ .rough-node .label,#chatgpt-mermaid-_r_ku_ .node .label,#chatgpt-mermaid-_r_ku_ .image-shape .label,#chatgpt-mermaid-_r_ku_ .icon-shape .label{text-align:center;}#chatgpt-mermaid-_r_ku_ .node.clickable{cursor:pointer;}#chatgpt-mermaid-_r_ku_ .root .anchor path{fill:rgb(175, 175, 175)!important;stroke-width:0;stroke:rgb(175, 175, 175);}#chatgpt-mermaid-_r_ku_ .arrowheadPath{fill:rgb(175, 175, 175);}#chatgpt-mermaid-_r_ku_ .edgePath .path{stroke:rgb(175, 175, 175);stroke-width:1px;}#chatgpt-mermaid-_r_ku_ .flowchart-link{stroke:rgb(175, 175, 175);fill:none;}#chatgpt-mermaid-_r_ku_ .edgeLabel{background-color:rgb(0, 0, 0);text-align:center;}#chatgpt-mermaid-_r_ku_ .edgeLabel p{background-color:rgb(0, 0, 0);}#chatgpt-mermaid-_r_ku_ .edgeLabel rect{opacity:0.5;background-color:rgb(0, 0, 0);fill:rgb(0, 0, 0);}#chatgpt-mermaid-_r_ku_ .labelBkg{background-color:rgba(0, 0, 0, 0.5);}#chatgpt-mermaid-_r_ku_ .cluster rect{fill:rgb(48, 48, 48);stroke:rgba(255, 255, 255, 0.15);stroke-width:1px;}#chatgpt-mermaid-_r_ku_ .cluster text{fill:rgb(237, 237, 237);}#chatgpt-mermaid-_r_ku_ .cluster span{color:rgb(237, 237, 237);}#chatgpt-mermaid-_r_ku_ div.mermaidTooltip{position:absolute;text-align:center;max-width:200px;padding:2px;font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";font-size:12px;background:rgb(48, 48, 48);border:1px solid rgba(255, 255, 255, 0.15);border-radius:2px;pointer-events:none;z-index:100;}#chatgpt-mermaid-_r_ku_ .flowchartTitleText{text-anchor:middle;font-size:18px;fill:rgb(237, 237, 237);}#chatgpt-mermaid-_r_ku_ rect.text{fill:none;stroke-width:0;}#chatgpt-mermaid-_r_ku_ .icon-shape,#chatgpt-mermaid-_r_ku_ .image-shape{background-color:rgb(0, 0, 0);text-align:center;}#chatgpt-mermaid-_r_ku_ .icon-shape p,#chatgpt-mermaid-_r_ku_ .image-shape p{background-color:rgb(0, 0, 0);padding:2px;}#chatgpt-mermaid-_r_ku_ .icon-shape .label rect,#chatgpt-mermaid-_r_ku_ .image-shape .label rect{opacity:0.5;background-color:rgb(0, 0, 0);fill:rgb(0, 0, 0);}#chatgpt-mermaid-_r_ku_ .label-icon{display:inline-block;height:1em;overflow:visible;vertical-align:-0.125em;}#chatgpt-mermaid-_r_ku_ .node .label-icon path{fill:currentColor;stroke:revert;stroke-width:revert;}#chatgpt-mermaid-_r_ku_ .node .neo-node{stroke:rgb(31, 78, 148);}#chatgpt-mermaid-_r_ku_ [data-look="neo"].node rect,#chatgpt-mermaid-_r_ku_ [data-look="neo"].cluster rect,#chatgpt-mermaid-_r_ku_ [data-look="neo"].node polygon{stroke:url(#chatgpt-mermaid-_r_ku_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_ku_ [data-look="neo"].swimlane.cluster rect{filter:none;}#chatgpt-mermaid-_r_ku_ [data-look="neo"].node path{stroke:url(#chatgpt-mermaid-_r_ku_-gradient);stroke-width:1px;}#chatgpt-mermaid-_r_ku_ [data-look="neo"].node .outer-path{filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_ku_ [data-look="neo"].node .neo-line path{stroke:rgb(31, 78, 148);filter:none;}#chatgpt-mermaid-_r_ku_ [data-look="neo"].node circle{stroke:url(#chatgpt-mermaid-_r_ku_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_ku_ [data-look="neo"].node circle .state-start{fill:#000000;}#chatgpt-mermaid-_r_ku_ [data-look="neo"].icon-shape .icon{fill:url(#chatgpt-mermaid-_r_ku_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_ku_ [data-look="neo"].icon-shape .icon-neo path{stroke:url(#chatgpt-mermaid-_r_ku_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_ku_ .node text{font-size:14px;font-weight:600;letter-spacing:normal;fill:rgb(153, 206, 255);}#chatgpt-mermaid-_r_ku_ .edgeLabels text{font-size:13px;font-weight:600;letter-spacing:-0.08px;fill:rgb(153, 206, 255);}#chatgpt-mermaid-_r_ku_ .node tspan[font-weight="normal"],#chatgpt-mermaid-_r_ku_ .edgeLabels tspan[font-weight="normal"]{font-weight:600;}#chatgpt-mermaid-_r_ku_ .edgeLabel .label rect{opacity:1;rx:13px;ry:13px;fill:rgb(0, 14, 26);stroke:rgb(26, 62, 95);stroke-width:1px;}#chatgpt-mermaid-_r_ku_ .node rect,#chatgpt-mermaid-_r_ku_ .node circle,#chatgpt-mermaid-_r_ku_ .node ellipse,#chatgpt-mermaid-_r_ku_ .node polygon,#chatgpt-mermaid-_r_ku_ .node path{fill:rgb(0, 40, 77);stroke:rgba(255, 255, 255, 0.1);stroke-width:1px;}#chatgpt-mermaid-_r_ku_ .node rect{rx:16px;ry:16px;}#chatgpt-mermaid-_r_ku_ .mermaid-decision .label-container{fill:rgb(0, 14, 26);stroke:rgb(26, 62, 95);stroke-dasharray:2,2;}#chatgpt-mermaid-_r_ku_ .edgePaths .flowchart-link{stroke:rgb(175, 175, 175);stroke-width:1px;stroke-linecap:round;stroke-linejoin:round;}#chatgpt-mermaid-_r_ku_ .marker{fill:rgb(175, 175, 175);stroke:rgb(175, 175, 175);}#chatgpt-mermaid-_r_ku_ :root{--mermaid-font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";}接收价格试算请求校验租户与应用授权查询SKU及商品状态定位有效价格表读取有效规则版本匹配区域、渠道、客户等级、数量是否存在匹配规则检查显式基础价格规则基础规则是否存在返回定价失败计算基础价格按优先级和具体度排序是否存在同级冲突返回规则冲突错误执行命中规则金额与币种校验生成报价及价格快照返回报价结果否否是是是否





建议定义统一价格计算接口：
public interface PricingEngine {

    PriceQuote quote(PriceRequest request);
}


价格计算输入对象：
public record PriceRequest(
        UUID tenantId,
        UUID appId,
        UUID skuId,
        String currency,
        String region,
        String channel,
        String customerTier,
        long quantity,
        Instant quotedAt
) {}


价格计算输出对象：
public record PriceQuote(
        UUID quoteId,
        UUID skuId,
        String currency,
        long quantity,
        long unitPrice,
        long totalAmount,
        long priceListVersion,
        List<UUID> matchedRuleIds,
        Instant quotedAt,
        Instant expiresAt
) {}


上述对象是领域层模型。正式实现时还需补充价格精度、舍入规则、报价签名或服务端报价记录，以及税费是否包含在报价中的明确约定。
四、OpenAPI 3.0 接口设计
4.1 API 设计约定
统一接口前缀：
/api/v1


统一请求头：
Header	必须	用途
Authorization	是	Bearer Token
X-Tenant-Id	是	当前租户上下文
X-App-Id	是	当前应用
X-Request-Id	建议	请求追踪
Idempotency-Key	写操作必须	请求幂等
If-Match	并发更新时	版本校验
重要：X-Tenant-Id 和 X-App-Id 不能作为可信身份来源，服务端必须根据 Token 和 IAM 授权结果校验其合法性。
4.2 商品管理 API
方法	URL	功能
POST	/products	创建商品
GET	/products/{productId}	查询商品
PUT	/products/{productId}	更新商品
GET	/products	分页查询商品
POST	/products/{productId}/skus	创建 SKU
PUT	/skus/{skuId}	更新 SKU
GET	/skus/{skuId}	查询 SKU
POST	/products/{productId}/submit-review	提交审核
POST	/products/{productId}/approve	审核通过
POST	/products/{productId}/reject	审核驳回
POST	/products/{productId}/publish	发布商品
POST	/products/{productId}/off-shelf	下架商品
4.3 定价 API
方法	URL	功能
POST	/price-lists	创建价格表
GET	/price-lists	查询价格表
POST	/price-lists/{id}/prices	配置 SKU 价格
POST	/price-rules	创建定价规则
PUT	/price-rules/{id}	修改草稿规则
POST	/price-rules/{id}/validate	校验规则
POST	/price-rules/{id}/publish	发布规则
POST	/prices/quote	价格试算
GET	/prices/quotes/{quoteId}	查询报价记录
GET	/price-rules/{id}/versions	查询规则版本
4.4 渠道授权 API
方法	URL	功能
POST	/product-grants	创建授权
GET	/product-grants	查询授权
POST	/product-grants/{id}/revoke	撤销授权
GET	/channel/products	查询渠道可见商品
4.5 OpenAPI 核心 Schema 示例
以下展示商品创建与报价两个核心接口的契约形式。正式 OpenAPI 文件应继续覆盖所有接口、错误码、安全方案、分页和数据模型。

openapi: 3.0.3
info:
  title: Product Center API
  version: 2.0.0
  description: Public Commerce Platform Product Service

servers:
  - url: /api/v1

security:
  - bearerAuth: []

paths:
  /products:
    post:
      summary: Create product
      operationId: createProduct
      parameters:
        - in: header
          name: X-Tenant-Id
          required: true
          schema:
            type: string
            format: uuid
        - in: header
          name: X-App-Id
          required: true
          schema:
            type: string
            format: uuid
        - in: header
          name: Idempotency-Key
          required: true
          schema:
            type: string
            maxLength: 128
      requestBody:
        required: true
        content:
          application/json:
            schema:
              $ref: '#/components/schemas/CreateProductRequest'
      responses:
        '201':
          description: Product created
          content:
            application/json:
              schema:
                $ref: '#/components/schemas/ProductResponse'
        '400':
          description: Invalid request
        '409':
          description: Duplicate product code or conflict
        '403':
          description: Forbidden

  /prices/quote:
    post:
      summary: Calculate product price
      operationId: quotePrice
      requestBody:
        required: true
        content:
          application/json:
            schema:
              $ref: '#/components/schemas/PriceQuoteRequest'
      responses:
        '200':
          description: Price calculated
          content:
            application/json:
              schema:
                $ref: '#/components/schemas/PriceQuoteResponse'
        '422':
          description: No matching price rule
        '409':
          description: Pricing rule conflict

components:
  securitySchemes:
    bearerAuth:
      type: http
      scheme: bearer
      bearerFormat: JWT

  schemas:
    CreateProductRequest:
      type: object
      required:
        - productCode
        - productName
        - productType
        - categoryId
      properties:
        productCode:
          type: string
          maxLength: 64
        productName:
          type: string
          maxLength: 256
        productType:
          type: string
          enum:
            - PHYSICAL
            - VIRTUAL
            - SERVICE
            - SOFTWARE
            - ENERGY_SERVICE
        categoryId:
          type: string
          format: uuid
        description:
          type: string

    ProductResponse:
      type: object
      properties:
        id:
          type: string
          format: uuid
        productCode:
          type: string
        productName:
          type: string
        lifecycleState:
          type: string
        version:
          type: integer
          format: int64

    PriceQuoteRequest:
      type: object
      required:
        - skuId
        - currency
        - quantity
      properties:
        skuId:
          type: string
          format: uuid
        currency:
          type: string
          minLength: 3
          maxLength: 3
        region:
          type: string
        channel:
          type: string
        customerTier:
          type: string
        quantity:
          type: integer
          minimum: 1

    PriceQuoteResponse:
      type: object
      properties:
        quoteId:
          type: string
          format: uuid
        skuId:
          type: string
          format: uuid
        currency:
          type: string
        quantity:
          type: integer
        unitPrice:
          type: integer
          format: int64
        totalAmount:
          type: integer
          format: int64
        priceListVersion:
          type: integer
          format: int64
        matchedRuleIds:
          type: array
          items:
            type: string
            format: uuid
        quotedAt:
          type: string
          format: date-time
        expiresAt:
          type: string
          format: date-time



4.6 统一响应与错误码
统一响应结构建议：
{
  "code": "SUCCESS",
  "message": "Success",
  "data": {},
  "requestId": "request-id",
  "timestamp": "2026-12-17T02:00:00Z"
}


业务错误码建议：
错误码	HTTP	含义
PRODUCT_NOT_FOUND	404	商品不存在
SKU_NOT_FOUND	404	SKU 不存在
PRODUCT_STATE_INVALID	409	商品状态不允许当前操作
SKU_REQUIRED	422	商品没有有效 SKU
PRODUCT_NOT_AUTHORIZED	403	商品未授权
PRICE_RULE_NOT_FOUND	422	没有匹配价格规则
PRICE_RULE_CONFLICT	409	定价规则冲突
PRICE_QUOTE_EXPIRED	409	报价过期
VERSION_CONFLICT	409	并发版本冲突
IDEMPOTENCY_CONFLICT	409	相同幂等键对应不同请求
TENANT_ACCESS_DENIED	403	租户访问越权
错误响应必须保留 requestId，并将内部异常与对外错误信息隔离，避免暴露 SQL、密钥或内部实现细节。
五、事件契约与跨服务协作
5.1 商品中心事件
建议统一使用 CloudEvents 思路定义事件信封：
{
  "specversion": "1.0",
  "id": "event-uuid",
  "source": "product-center",
  "type": "com.platform.product.published.v1",
  "subject": "product/product-uuid",
  "time": "2026-12-17T02:00:00Z",
  "datacontenttype": "application/json",
  "data": {
    "tenantId": "tenant-uuid",
    "productId": "product-uuid",
    "productVersion": 2,
    "appId": "app-uuid",
    "channelCode": "WEB"
  }
}


事件名称和版本必须稳定，消费者不能依赖未公开的内部数据库字段。
5.2 事件订阅关系
事件	消费者	消费目的
ProductPublished	搜索服务	更新商品索引
ProductPublished	渠道系统	同步商品信息
ProductOffShelf	搜索服务	删除或隐藏索引
PriceRulePublished	定价缓存	刷新规则缓存
ProductUpdated	数据分析	商品数据同步
订单中心不应仅依赖商品发布事件获取交易价格。创建订单时仍需要通过商品中心和定价能力获得当前有效商品及报价，并保存交易快照。
5.3 事件可靠性
事件投递采用以下机制：
1. 商品业务数据与 Outbox 事件在同一个 PostgreSQL 事务内提交。
2. Outbox Publisher 定时或持续扫描待发送事件。
3. 发送成功后更新 published_at。
4. 发送失败增加重试次数，采用退避策略。
5. 超过重试阈值进入异常处理队列并触发告警。
6. 消费者使用 Inbox 或唯一事件 ID 保证幂等。
7. 事件重复投递不得造成重复发布、重复授权等业务副作用。
六、Java 21 工程设计
6.1 推荐 Maven 工程结构
product-center/
├── pom.xml
├── product-center-app/
│   ├── pom.xml
│   └── src/main/java/com/platform/product/
│       ├── ProductCenterApplication.java
│       ├── interface/
│       │   ├── rest/
│       │   ├── dto/
│       │   └── assembler/
│       ├── application/
│       │   ├── product/
│       │   ├── sku/
│       │   ├── pricing/
│       │   └── publishing/
│       ├── domain/
│       │   ├── product/
│       │   ├── sku/
│       │   ├── pricing/
│       │   ├── publishing/
│       │   └── shared/
│       └── infrastructure/
│           ├── persistence/
│           ├── messaging/
│           ├── cache/
│           ├── storage/
│           └── security/
├── product-center-common/
│   ├── pom.xml
│   └── src/main/java/
├── product-center-test/
│   ├── pom.xml
│   └── src/test/
├── db/
│   └── migration/
├── api/
│   └── openapi.yaml
├── docs/
│   ├── PRD.md
│   ├── ARCHITECTURE.md
│   ├── DATA_DICTIONARY.md
│   └── IMPLEMENTATION_PLAN.md
└── deploy/
    ├── Dockerfile
    └── docker-compose.yml


说明：interface 在 Java 中是关键字，不能直接作为普通包名。实际工程建议使用 interfaces 或 adapter.in，例如：
com.platform.product.adapter.in.rest


以上目录结构应以实际可编译的 Maven 模块依赖关系为准，避免将所有模块都放在一个包下形成伪分层。
6.2 分层依赖原则
#chatgpt-mermaid-_r_m9_{font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";font-size:16px;fill:rgb(237, 237, 237);}@keyframes edge-animation-frame{from{stroke-dashoffset:0;}}@keyframes dash{to{stroke-dashoffset:0;}}#chatgpt-mermaid-_r_m9_ .edge-animation-slow{stroke-dasharray:9,5!important;stroke-dashoffset:900;animation:dash 50s linear infinite;stroke-linecap:round;}#chatgpt-mermaid-_r_m9_ .edge-animation-fast{stroke-dasharray:9,5!important;stroke-dashoffset:900;animation:dash 20s linear infinite;stroke-linecap:round;}#chatgpt-mermaid-_r_m9_ .error-icon{fill:rgb(48, 48, 48);}#chatgpt-mermaid-_r_m9_ .error-text{fill:rgb(237, 237, 237);stroke:rgb(237, 237, 237);}#chatgpt-mermaid-_r_m9_ .edge-thickness-normal{stroke-width:1px;}#chatgpt-mermaid-_r_m9_ .edge-thickness-thick{stroke-width:3.5px;}#chatgpt-mermaid-_r_m9_ .edge-pattern-solid{stroke-dasharray:0;}#chatgpt-mermaid-_r_m9_ .edge-thickness-invisible{stroke-width:0;fill:none;}#chatgpt-mermaid-_r_m9_ .edge-pattern-dashed{stroke-dasharray:3;}#chatgpt-mermaid-_r_m9_ .edge-pattern-dotted{stroke-dasharray:2;}#chatgpt-mermaid-_r_m9_ .marker{fill:rgb(175, 175, 175);stroke:rgb(175, 175, 175);}#chatgpt-mermaid-_r_m9_ .marker.cross{stroke:rgb(175, 175, 175);}#chatgpt-mermaid-_r_m9_ svg{font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";font-size:16px;}#chatgpt-mermaid-_r_m9_ p{margin:0;}#chatgpt-mermaid-_r_m9_ .label{font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";color:rgb(237, 237, 237);}#chatgpt-mermaid-_r_m9_ .cluster-label text{fill:rgb(237, 237, 237);}#chatgpt-mermaid-_r_m9_ .cluster-label span{color:rgb(237, 237, 237);}#chatgpt-mermaid-_r_m9_ .cluster-label span p{background-color:transparent;}#chatgpt-mermaid-_r_m9_ .label text,#chatgpt-mermaid-_r_m9_ span{fill:rgb(237, 237, 237);color:rgb(237, 237, 237);}#chatgpt-mermaid-_r_m9_ .node rect,#chatgpt-mermaid-_r_m9_ .node circle,#chatgpt-mermaid-_r_m9_ .node ellipse,#chatgpt-mermaid-_r_m9_ .node polygon,#chatgpt-mermaid-_r_m9_ .node path{fill:rgb(9, 23, 44);stroke:rgb(31, 78, 148);stroke-width:1px;}#chatgpt-mermaid-_r_m9_ .rough-node .label text,#chatgpt-mermaid-_r_m9_ .node .label text,#chatgpt-mermaid-_r_m9_ .image-shape .label,#chatgpt-mermaid-_r_m9_ .icon-shape .label{text-anchor:middle;}#chatgpt-mermaid-_r_m9_ .node .katex path{fill:#000;stroke:#000;stroke-width:1px;}#chatgpt-mermaid-_r_m9_ .rough-node .label,#chatgpt-mermaid-_r_m9_ .node .label,#chatgpt-mermaid-_r_m9_ .image-shape .label,#chatgpt-mermaid-_r_m9_ .icon-shape .label{text-align:center;}#chatgpt-mermaid-_r_m9_ .node.clickable{cursor:pointer;}#chatgpt-mermaid-_r_m9_ .root .anchor path{fill:rgb(175, 175, 175)!important;stroke-width:0;stroke:rgb(175, 175, 175);}#chatgpt-mermaid-_r_m9_ .arrowheadPath{fill:rgb(175, 175, 175);}#chatgpt-mermaid-_r_m9_ .edgePath .path{stroke:rgb(175, 175, 175);stroke-width:1px;}#chatgpt-mermaid-_r_m9_ .flowchart-link{stroke:rgb(175, 175, 175);fill:none;}#chatgpt-mermaid-_r_m9_ .edgeLabel{background-color:rgb(0, 0, 0);text-align:center;}#chatgpt-mermaid-_r_m9_ .edgeLabel p{background-color:rgb(0, 0, 0);}#chatgpt-mermaid-_r_m9_ .edgeLabel rect{opacity:0.5;background-color:rgb(0, 0, 0);fill:rgb(0, 0, 0);}#chatgpt-mermaid-_r_m9_ .labelBkg{background-color:rgba(0, 0, 0, 0.5);}#chatgpt-mermaid-_r_m9_ .cluster rect{fill:rgb(48, 48, 48);stroke:rgba(255, 255, 255, 0.15);stroke-width:1px;}#chatgpt-mermaid-_r_m9_ .cluster text{fill:rgb(237, 237, 237);}#chatgpt-mermaid-_r_m9_ .cluster span{color:rgb(237, 237, 237);}#chatgpt-mermaid-_r_m9_ div.mermaidTooltip{position:absolute;text-align:center;max-width:200px;padding:2px;font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";font-size:12px;background:rgb(48, 48, 48);border:1px solid rgba(255, 255, 255, 0.15);border-radius:2px;pointer-events:none;z-index:100;}#chatgpt-mermaid-_r_m9_ .flowchartTitleText{text-anchor:middle;font-size:18px;fill:rgb(237, 237, 237);}#chatgpt-mermaid-_r_m9_ rect.text{fill:none;stroke-width:0;}#chatgpt-mermaid-_r_m9_ .icon-shape,#chatgpt-mermaid-_r_m9_ .image-shape{background-color:rgb(0, 0, 0);text-align:center;}#chatgpt-mermaid-_r_m9_ .icon-shape p,#chatgpt-mermaid-_r_m9_ .image-shape p{background-color:rgb(0, 0, 0);padding:2px;}#chatgpt-mermaid-_r_m9_ .icon-shape .label rect,#chatgpt-mermaid-_r_m9_ .image-shape .label rect{opacity:0.5;background-color:rgb(0, 0, 0);fill:rgb(0, 0, 0);}#chatgpt-mermaid-_r_m9_ .label-icon{display:inline-block;height:1em;overflow:visible;vertical-align:-0.125em;}#chatgpt-mermaid-_r_m9_ .node .label-icon path{fill:currentColor;stroke:revert;stroke-width:revert;}#chatgpt-mermaid-_r_m9_ .node .neo-node{stroke:rgb(31, 78, 148);}#chatgpt-mermaid-_r_m9_ [data-look="neo"].node rect,#chatgpt-mermaid-_r_m9_ [data-look="neo"].cluster rect,#chatgpt-mermaid-_r_m9_ [data-look="neo"].node polygon{stroke:url(#chatgpt-mermaid-_r_m9_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_m9_ [data-look="neo"].swimlane.cluster rect{filter:none;}#chatgpt-mermaid-_r_m9_ [data-look="neo"].node path{stroke:url(#chatgpt-mermaid-_r_m9_-gradient);stroke-width:1px;}#chatgpt-mermaid-_r_m9_ [data-look="neo"].node .outer-path{filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_m9_ [data-look="neo"].node .neo-line path{stroke:rgb(31, 78, 148);filter:none;}#chatgpt-mermaid-_r_m9_ [data-look="neo"].node circle{stroke:url(#chatgpt-mermaid-_r_m9_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_m9_ [data-look="neo"].node circle .state-start{fill:#000000;}#chatgpt-mermaid-_r_m9_ [data-look="neo"].icon-shape .icon{fill:url(#chatgpt-mermaid-_r_m9_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_m9_ [data-look="neo"].icon-shape .icon-neo path{stroke:url(#chatgpt-mermaid-_r_m9_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_m9_ .node text{font-size:14px;font-weight:600;letter-spacing:normal;fill:rgb(153, 206, 255);}#chatgpt-mermaid-_r_m9_ .edgeLabels text{font-size:13px;font-weight:600;letter-spacing:-0.08px;fill:rgb(153, 206, 255);}#chatgpt-mermaid-_r_m9_ .node tspan[font-weight="normal"],#chatgpt-mermaid-_r_m9_ .edgeLabels tspan[font-weight="normal"]{font-weight:600;}#chatgpt-mermaid-_r_m9_ .edgeLabel .label rect{opacity:1;rx:13px;ry:13px;fill:rgb(0, 14, 26);stroke:rgb(26, 62, 95);stroke-width:1px;}#chatgpt-mermaid-_r_m9_ .node rect,#chatgpt-mermaid-_r_m9_ .node circle,#chatgpt-mermaid-_r_m9_ .node ellipse,#chatgpt-mermaid-_r_m9_ .node polygon,#chatgpt-mermaid-_r_m9_ .node path{fill:rgb(0, 40, 77);stroke:rgba(255, 255, 255, 0.1);stroke-width:1px;}#chatgpt-mermaid-_r_m9_ .node rect{rx:16px;ry:16px;}#chatgpt-mermaid-_r_m9_ .mermaid-decision .label-container{fill:rgb(0, 14, 26);stroke:rgb(26, 62, 95);stroke-dasharray:2,2;}#chatgpt-mermaid-_r_m9_ .edgePaths .flowchart-link{stroke:rgb(175, 175, 175);stroke-width:1px;stroke-linecap:round;stroke-linejoin:round;}#chatgpt-mermaid-_r_m9_ .marker{fill:rgb(175, 175, 175);stroke:rgb(175, 175, 175);}#chatgpt-mermaid-_r_m9_ :root{--mermaid-font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";}REST AdapterApplication LayerDomain LayerDomain PortsInfrastructure AdapterPostgreSQLMessage BrokerObject Storage





必须遵循：
- Domain 不依赖 Spring。
- Domain 不依赖数据库 ORM。
- Domain 不直接调用 MQ。
- Application 负责事务编排。
- Infrastructure 实现 Repository、EventPublisher 等接口。
- Controller 只做协议转换、参数校验和调用应用服务。
- DTO 与领域对象分离。
- 不允许将 JPA Entity 直接作为 API 返回对象。
6.3 核心领域对象
商品状态：
public enum ProductState {
    DRAFT,
    PENDING_REVIEW,
    APPROVED,
    REJECTED,
    PUBLISHED,
    OFF_SHELF,
    ARCHIVED
}


商品实体建议：
public record ProductId(UUID value) {}

public record ProductCode(String value) {}

public record Product(
        ProductId id,
        UUID tenantId,
        ProductCode code,
        String name,
        ProductType type,
        UUID categoryId,
        ProductState state,
        long version
) {}


状态迁移不应通过直接 setState 实现，而是通过领域行为控制：
public interface ProductLifecycle {

    Product submitForReview(Product product);

    Product approve(Product product);

    Product reject(Product product, String reason);

    Product publish(Product product);

    Product offShelf(Product product);
}


这里的接口只是结构示意，实际实现应由领域对象或领域服务执行状态校验，并返回明确的业务结果。
6.4 定价计算核心规范
金额计算禁止使用 double 或 float。
public record Money(
        long amountMinor,
        String currency
) {
    public Money {
        if (currency == null || currency.length() != 3) {
            throw new IllegalArgumentException("Invalid currency");
        }
        if (amountMinor < 0) {
            throw new IllegalArgumentException("Negative amount");
        }
    }
}


折扣以 basis points 表示，10000 表示 100%，9000 表示 90%。计算时使用 BigInteger 或经过范围验证的整数运算，明确舍入策略，并避免 long 乘法溢出。

建议统一采用：
- 中间计算：足够精度的整数或 BigInteger。
- 货币最小单位：long。
- 折扣比例：整数 basis points。
- 舍入规则：按币种和业务约定配置，默认不得在不同模块各自处理。
- 税费：作为独立金额组成部分，不混入商品基础价格字段。
七、测试方案与验收用例
测试不仅验证接口能不能调用，还要验证价格正确性、租户隔离、并发一致性和事件可靠性。
7.1 测试分层
测试层	测试内容	建议工具
单元测试	商品状态机、SKU、定价规则	JUnit 5
集成测试	Repository、事务、数据库约束	Testcontainers
API 测试	请求、响应、权限、错误码	REST Assured
并发测试	价格发布、商品更新、幂等	JUnit + 并发测试
安全测试	越权访问、租户隔离、注入	OWASP ZAP
性能测试	商品查询、价格试算	k6
契约测试	API、事件兼容性	OpenAPI / Pact
7.2 重点测试用例
编号	场景	预期结果
TC001	创建正常商品	创建成功，状态 DRAFT
TC002	相同租户重复商品编码	拒绝创建
TC003	商品没有 SKU 提交发布	拒绝
TC004	SKU 规格组合重复	拒绝
TC005	未审核商品直接发布	拒绝
TC006	审核通过后发布	发布成功
TC007	未授权应用查询商品	返回 403
TC008	不同租户查询对方商品	返回 403 或不暴露资源存在性
TC009	无匹配价格规则	返回 PRICE_RULE_NOT_FOUND
TC010	两条规则优先级及具体度相同且冲突	禁止发布
TC011	阶梯价格数量边界	返回正确价格
TC012	价格规则修改后历史报价查询	历史版本不变
TC013	报价过期后创建交易	拒绝使用过期报价
TC014	同一幂等键重复请求	返回相同业务结果
TC015	相同幂等键不同请求内容	返回 409
TC016	商品发布与数据库提交同时发生	事件与商品数据一致
TC017	Outbox 重复发送	消费端不重复处理
TC018	两人同时修改商品	版本冲突，不能静默覆盖
TC019	商品下架后查询历史订单引用	历史商品快照仍可读取
TC020	商品中心尝试写库存事实	不允许，库存由库存中心管理
7.3 定价专项测试
定价模块需要独立测试，建议至少覆盖：
- 价格表优先级。
- 区域、渠道、客户等级的组合匹配。
- 数量阶梯的最小值、最大值和边界值。
- 固定价与折扣价的优先级。
- 多规则同时命中。
- 同优先级冲突。
- 无规则匹配。
- 基础价格显式兜底。
- 币种不一致。
- 报价有效期。
- 规则发布前后历史版本一致性。
- 大金额计算及整数溢出。
- 不同币种舍入精度。
- 并发发布与报价请求。
建议对定价引擎进行属性测试：对于同一组输入、同一版本规则和同一计算时间，结果必须确定且可重复。
八、Docker 部署及运行设计
首期采用 Docker 容器化部署，数据库和对象存储独立部署。后续迁移 Kubernetes 时，商品中心应用本身不需要重写。
8.1 部署拓扑
#chatgpt-mermaid-_r_mu_{font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";font-size:16px;fill:rgb(237, 237, 237);}@keyframes edge-animation-frame{from{stroke-dashoffset:0;}}@keyframes dash{to{stroke-dashoffset:0;}}#chatgpt-mermaid-_r_mu_ .edge-animation-slow{stroke-dasharray:9,5!important;stroke-dashoffset:900;animation:dash 50s linear infinite;stroke-linecap:round;}#chatgpt-mermaid-_r_mu_ .edge-animation-fast{stroke-dasharray:9,5!important;stroke-dashoffset:900;animation:dash 20s linear infinite;stroke-linecap:round;}#chatgpt-mermaid-_r_mu_ .error-icon{fill:rgb(48, 48, 48);}#chatgpt-mermaid-_r_mu_ .error-text{fill:rgb(237, 237, 237);stroke:rgb(237, 237, 237);}#chatgpt-mermaid-_r_mu_ .edge-thickness-normal{stroke-width:1px;}#chatgpt-mermaid-_r_mu_ .edge-thickness-thick{stroke-width:3.5px;}#chatgpt-mermaid-_r_mu_ .edge-pattern-solid{stroke-dasharray:0;}#chatgpt-mermaid-_r_mu_ .edge-thickness-invisible{stroke-width:0;fill:none;}#chatgpt-mermaid-_r_mu_ .edge-pattern-dashed{stroke-dasharray:3;}#chatgpt-mermaid-_r_mu_ .edge-pattern-dotted{stroke-dasharray:2;}#chatgpt-mermaid-_r_mu_ .marker{fill:rgb(175, 175, 175);stroke:rgb(175, 175, 175);}#chatgpt-mermaid-_r_mu_ .marker.cross{stroke:rgb(175, 175, 175);}#chatgpt-mermaid-_r_mu_ svg{font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";font-size:16px;}#chatgpt-mermaid-_r_mu_ p{margin:0;}#chatgpt-mermaid-_r_mu_ .label{font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";color:rgb(237, 237, 237);}#chatgpt-mermaid-_r_mu_ .cluster-label text{fill:rgb(237, 237, 237);}#chatgpt-mermaid-_r_mu_ .cluster-label span{color:rgb(237, 237, 237);}#chatgpt-mermaid-_r_mu_ .cluster-label span p{background-color:transparent;}#chatgpt-mermaid-_r_mu_ .label text,#chatgpt-mermaid-_r_mu_ span{fill:rgb(237, 237, 237);color:rgb(237, 237, 237);}#chatgpt-mermaid-_r_mu_ .node rect,#chatgpt-mermaid-_r_mu_ .node circle,#chatgpt-mermaid-_r_mu_ .node ellipse,#chatgpt-mermaid-_r_mu_ .node polygon,#chatgpt-mermaid-_r_mu_ .node path{fill:rgb(9, 23, 44);stroke:rgb(31, 78, 148);stroke-width:1px;}#chatgpt-mermaid-_r_mu_ .rough-node .label text,#chatgpt-mermaid-_r_mu_ .node .label text,#chatgpt-mermaid-_r_mu_ .image-shape .label,#chatgpt-mermaid-_r_mu_ .icon-shape .label{text-anchor:middle;}#chatgpt-mermaid-_r_mu_ .node .katex path{fill:#000;stroke:#000;stroke-width:1px;}#chatgpt-mermaid-_r_mu_ .rough-node .label,#chatgpt-mermaid-_r_mu_ .node .label,#chatgpt-mermaid-_r_mu_ .image-shape .label,#chatgpt-mermaid-_r_mu_ .icon-shape .label{text-align:center;}#chatgpt-mermaid-_r_mu_ .node.clickable{cursor:pointer;}#chatgpt-mermaid-_r_mu_ .root .anchor path{fill:rgb(175, 175, 175)!important;stroke-width:0;stroke:rgb(175, 175, 175);}#chatgpt-mermaid-_r_mu_ .arrowheadPath{fill:rgb(175, 175, 175);}#chatgpt-mermaid-_r_mu_ .edgePath .path{stroke:rgb(175, 175, 175);stroke-width:1px;}#chatgpt-mermaid-_r_mu_ .flowchart-link{stroke:rgb(175, 175, 175);fill:none;}#chatgpt-mermaid-_r_mu_ .edgeLabel{background-color:rgb(0, 0, 0);text-align:center;}#chatgpt-mermaid-_r_mu_ .edgeLabel p{background-color:rgb(0, 0, 0);}#chatgpt-mermaid-_r_mu_ .edgeLabel rect{opacity:0.5;background-color:rgb(0, 0, 0);fill:rgb(0, 0, 0);}#chatgpt-mermaid-_r_mu_ .labelBkg{background-color:rgba(0, 0, 0, 0.5);}#chatgpt-mermaid-_r_mu_ .cluster rect{fill:rgb(48, 48, 48);stroke:rgba(255, 255, 255, 0.15);stroke-width:1px;}#chatgpt-mermaid-_r_mu_ .cluster text{fill:rgb(237, 237, 237);}#chatgpt-mermaid-_r_mu_ .cluster span{color:rgb(237, 237, 237);}#chatgpt-mermaid-_r_mu_ div.mermaidTooltip{position:absolute;text-align:center;max-width:200px;padding:2px;font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";font-size:12px;background:rgb(48, 48, 48);border:1px solid rgba(255, 255, 255, 0.15);border-radius:2px;pointer-events:none;z-index:100;}#chatgpt-mermaid-_r_mu_ .flowchartTitleText{text-anchor:middle;font-size:18px;fill:rgb(237, 237, 237);}#chatgpt-mermaid-_r_mu_ rect.text{fill:none;stroke-width:0;}#chatgpt-mermaid-_r_mu_ .icon-shape,#chatgpt-mermaid-_r_mu_ .image-shape{background-color:rgb(0, 0, 0);text-align:center;}#chatgpt-mermaid-_r_mu_ .icon-shape p,#chatgpt-mermaid-_r_mu_ .image-shape p{background-color:rgb(0, 0, 0);padding:2px;}#chatgpt-mermaid-_r_mu_ .icon-shape .label rect,#chatgpt-mermaid-_r_mu_ .image-shape .label rect{opacity:0.5;background-color:rgb(0, 0, 0);fill:rgb(0, 0, 0);}#chatgpt-mermaid-_r_mu_ .label-icon{display:inline-block;height:1em;overflow:visible;vertical-align:-0.125em;}#chatgpt-mermaid-_r_mu_ .node .label-icon path{fill:currentColor;stroke:revert;stroke-width:revert;}#chatgpt-mermaid-_r_mu_ .node .neo-node{stroke:rgb(31, 78, 148);}#chatgpt-mermaid-_r_mu_ [data-look="neo"].node rect,#chatgpt-mermaid-_r_mu_ [data-look="neo"].cluster rect,#chatgpt-mermaid-_r_mu_ [data-look="neo"].node polygon{stroke:url(#chatgpt-mermaid-_r_mu_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_mu_ [data-look="neo"].swimlane.cluster rect{filter:none;}#chatgpt-mermaid-_r_mu_ [data-look="neo"].node path{stroke:url(#chatgpt-mermaid-_r_mu_-gradient);stroke-width:1px;}#chatgpt-mermaid-_r_mu_ [data-look="neo"].node .outer-path{filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_mu_ [data-look="neo"].node .neo-line path{stroke:rgb(31, 78, 148);filter:none;}#chatgpt-mermaid-_r_mu_ [data-look="neo"].node circle{stroke:url(#chatgpt-mermaid-_r_mu_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_mu_ [data-look="neo"].node circle .state-start{fill:#000000;}#chatgpt-mermaid-_r_mu_ [data-look="neo"].icon-shape .icon{fill:url(#chatgpt-mermaid-_r_mu_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_mu_ [data-look="neo"].icon-shape .icon-neo path{stroke:url(#chatgpt-mermaid-_r_mu_-gradient);filter:drop-shadow( 1px 2px 2px rgba(185,185,185,1));}#chatgpt-mermaid-_r_mu_ .node text{font-size:14px;font-weight:600;letter-spacing:normal;fill:rgb(153, 206, 255);}#chatgpt-mermaid-_r_mu_ .edgeLabels text{font-size:13px;font-weight:600;letter-spacing:-0.08px;fill:rgb(153, 206, 255);}#chatgpt-mermaid-_r_mu_ .node tspan[font-weight="normal"],#chatgpt-mermaid-_r_mu_ .edgeLabels tspan[font-weight="normal"]{font-weight:600;}#chatgpt-mermaid-_r_mu_ .edgeLabel .label rect{opacity:1;rx:13px;ry:13px;fill:rgb(0, 14, 26);stroke:rgb(26, 62, 95);stroke-width:1px;}#chatgpt-mermaid-_r_mu_ .node rect,#chatgpt-mermaid-_r_mu_ .node circle,#chatgpt-mermaid-_r_mu_ .node ellipse,#chatgpt-mermaid-_r_mu_ .node polygon,#chatgpt-mermaid-_r_mu_ .node path{fill:rgb(0, 40, 77);stroke:rgba(255, 255, 255, 0.1);stroke-width:1px;}#chatgpt-mermaid-_r_mu_ .node rect{rx:16px;ry:16px;}#chatgpt-mermaid-_r_mu_ .mermaid-decision .label-container{fill:rgb(0, 14, 26);stroke:rgb(26, 62, 95);stroke-dasharray:2,2;}#chatgpt-mermaid-_r_mu_ .edgePaths .flowchart-link{stroke:rgb(175, 175, 175);stroke-width:1px;stroke-linecap:round;stroke-linejoin:round;}#chatgpt-mermaid-_r_mu_ .marker{fill:rgb(175, 175, 175);stroke:rgb(175, 175, 175);}#chatgpt-mermaid-_r_mu_ :root{--mermaid-font-family:-apple-system-body,ui-sans-serif,-apple-system,system-ui,"Segoe UI",Helvetica,"Apple Color Emoji",Arial,sans-serif,"Segoe UI Emoji","Segoe UI Symbol";}Docker Host / Container RuntimeProduct CenterProduct Center 可选副本RedisOutbox Publisher业务应用 / 管理后台API GatewayPostgreSQL 外部数据库消息中间件对象存储监控与日志





注意：如果应用有多个副本，Outbox Publisher 必须支持多实例并发领取任务，建议使用数据库行锁和 FOR UPDATE SKIP LOCKED，避免重复竞争；即使重复发送，消费者仍必须幂等。
8.2 Dockerfile 示例

FROM eclipse-temurin:21-jre

WORKDIR /app

COPY product-center-app/target/product-center-app.jar app.jar

ENV JAVA_OPTS="-XX:MaxRAMPercentage=70.0"

EXPOSE 8080

ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar app.jar"]



生产环境建议进一步采用非 root 用户、镜像扫描、固定基础镜像版本、只读文件系统及密钥外部注入。
8.3 运行配置
spring:
  application:
    name: product-center

  datasource:
    url: ${DB_URL}
    username: ${DB_USERNAME}
    password: ${DB_PASSWORD}

  flyway:
    enabled: true
    locations: classpath:db/migration

management:
  endpoints:
    web:
      exposure:
        include: health,info,prometheus

  endpoint:
    health:
      probes:
        enabled: true


生产配置不应将数据库密码、对象存储密钥和 Token 密钥提交到 Git 仓库。
8.4 监控指标
指标	监控目标
API QPS	请求吞吐量
API P95 / P99	响应时间
HTTP 4xx / 5xx	请求及服务错误率
商品查询成功率	商品服务质量
价格试算成功率	定价服务质量
定价规则冲突数	规则运营质量
Outbox 积压量	事件投递质量
DB Connection Pool	数据库连接使用情况
Cache Hit Rate	缓存命中率
Tenant Access Denied	越权访问异常
九、研发里程碑与交付计划
建议采用 8 周作为首期研发估算基线。实际周期需要结合团队人数、后台前端是否独立开发、外部 IAM 和文件服务是否已具备进行调整。
阶段	周期	主要工作	交付标准
M1 领域与基础框架	第 1 周	Maven、分层、DB、IAM 接入	工程及基础设施可运行
M2 商品管理	第 2 周	SPU、SKU、类目、属性	商品 CRUD 完成
M3 商品发布	第 3 周	审核、发布、授权	生命周期闭环
M4 定价能力	第 4～5 周	价格表、规则、阶梯价格	价格试算通过
M5 开放 API 与事件	第 6 周	API、Outbox、Inbox	服务协作通过
M6 管理后台	第 6～7 周	商品及定价管理界面	核心运营功能可用
M7 集成与安全测试	第 8 周	联调、并发、安全、性能	验收测试通过
9.1 研发人员配置建议
角色	建议人数	主要职责
产品经理	1	PRD、业务规则、验收
架构 / 技术负责人	1	领域设计、技术方案、代码评审
Java 后端	2	商品、定价、发布、API
前端	1	管理后台
测试	1	功能、集成、自动化测试
DevOps	0.5	部署、CI/CD、监控
这是建议配置，不代表已经落实资源。若采用现有公共微服务基础能力，IAM、Tenant、App、审计、文件存储、API Gateway 等可以复用，能够降低商品中心自身的研发范围。
十、当前方案需要进一步冻结的业务规则
虽然技术方案已具备初步落地结构，但仍有一些业务规则不能仅凭技术设计替用户决定。
编号	待决策事项	建议默认方案	影响
B01	平台商品能否被多个租户销售	平台商品 + 显式授权	商品归属与授权
B02	SKU 是否允许跨商品复用	不允许	商品模型
B03	商品发布是否强制要求价格	按商品销售模式配置	发布校验
B04	报价有效期	默认 15 分钟，可配置	报价及下单
B05	报价是否含税	由价格表明确配置	交易金额
B06	是否允许负价格	不允许，优惠另行计算	金额安全
B07	多规则同时命中	明确优先级，冲突禁止发布	定价引擎
B08	商品发布后修改	新版本重新审核	商品历史
B09	价格规则发布后修改	生成新版本	价格追溯
B10	多币种汇率	首期不自动换汇	价格准确性
特别提醒：报价 15 分钟是建议默认值，不是已经确定的业务规则。 如果价格存在较强波动、客户合同价或能源实时价格场景，报价有效期需要按价格类型配置。
十一、最终交付清单与当前完成度
交付件	本轮状态	后续工作
总体技术架构	已形成设计	架构评审
数据模型	核心结构已形成	完整 DDL 约束与迁移脚本
OpenAPI	核心接口示例	补齐全量 Schema
事件契约	核心规范已形成	补齐全部事件 Payload
Java 工程	结构设计	实现并编译验证
Docker 部署	方案示例	实际构建与启动验证
测试用例	核心用例已形成	自动化测试代码
研发计划	初步计划	结合实际资源排期
当前结论： 商品中心 V2.0 的核心设计框架已经形成，但以上内容还不能直接等同于完整可交付的软件工程。特别是数据库全量约束、价格规则版本化、OpenAPI 全量定义、授权隔离和自动化测试，必须在代码交付前完成。

建议下一步直接进入工程实现阶段，按以下顺序推进：
1. 先完成数据库 V2.0 全量 Flyway Migration。
2. 实现商品、SKU、类目、属性的完整 CRUD。
3. 实现定价规则版本化及确定性价格引擎。
4. 实现商品审核、发布、渠道授权。
5. 补齐 OpenAPI、Outbox / Inbox、自动化测试。
6. 生成 Docker 可运行工程并执行 Maven 构建、集成测试。