# 依赖许可证台账

生成时间：2026-12-14 16:19 UTC　组件总数：222

由 `python backend/scripts/generate_sbom.py` 生成，依赖变更后需重新执行；物料清单见 [eap-sbom.json](file:///F:/pari/Project/agent%20managent/docs/sbom/eap-sbom.json)。

## 1. 许可证分布

| 许可证 | 组件数 |
| --- | --- |
| MIT | 201 |
| ISC | 10 |
| Apache-2.0 | 4 |
| BSD-3-Clause | 3 |
| LGPL-3.0 | 2 |
| CC-BY-4.0 | 1 |
| 0BSD | 1 |

## 2. 风险分级

| 分级 | 含义 | 处置要求 |
| --- | --- | --- |
| 宽松 | MIT/ISC/Apache-2.0/BSD 等 | 保留版权与许可声明即可分发 |
| 弱互惠 | LGPL/MPL/EPL | 允许动态链接使用，修改库本身需开源，须保留声明 |
| 禁止 | AGPL/SSPL | 未经法务评估不得引入；Grafana 已按此规则排除 |
| 待确认 | 无许可证元数据 | 需人工核对上游仓库 LICENSE 文件 |

### 弱互惠（2）

| 组件 | 版本 | 许可证 |
| --- | --- | --- |
| psycopg | 3.2.10 | LGPL-3.0 |
| psycopg_pool | 3.2.6 | LGPL-3.0 |

### 宽松（220）

| 组件 | 版本 | 许可证 |
| --- | --- | --- |
| @ant-design/colors | 7.2.1 | MIT |
| @ant-design/cssinjs | 1.24.0 | MIT |
| @ant-design/cssinjs-utils | 1.1.3 | MIT |
| @ant-design/fast-color | 2.0.6 | MIT |
| @ant-design/icons | 5.6.1 | MIT |
| @ant-design/icons-svg | 4.6.0 | MIT |
| @ant-design/react-slick | 1.1.2 | MIT |
| @babel/code-frame | 7.29.17 | MIT |
| @babel/compat-data | 7.29.17 | MIT |
| @babel/core | 7.29.17 | MIT |
| @babel/generator | 7.29.17 | MIT |
| @babel/helper-compilation-targets | 7.29.17 | MIT |
| @babel/helper-globals | 7.29.17 | MIT |
| @babel/helper-module-imports | 7.29.17 | MIT |
| @babel/helper-module-transforms | 7.29.17 | MIT |
| @babel/helper-plugin-utils | 7.29.17 | MIT |
| @babel/helper-string-parser | 7.29.17 | MIT |
| @babel/helper-validator-identifier | 7.29.17 | MIT |
| @babel/helper-validator-option | 7.29.17 | MIT |
| @babel/helpers | 7.29.17 | MIT |
| @babel/parser | 7.29.18 | MIT |
| @babel/plugin-transform-react-jsx-self | 7.29.7 | MIT |
| @babel/plugin-transform-react-jsx-source | 7.29.7 | MIT |
| @babel/runtime | 7.29.17 | MIT |
| @babel/template | 7.29.17 | MIT |
| @babel/traverse | 7.29.18 | MIT |
| @babel/types | 7.29.18 | MIT |
| @emotion/hash | 0.8.0 | MIT |
| @emotion/unitless | 0.7.5 | MIT |
| @esbuild/aix-ppc64 | 0.25.12 | MIT |
| @esbuild/android-arm | 0.25.12 | MIT |
| @esbuild/android-arm64 | 0.25.12 | MIT |
| @esbuild/android-x64 | 0.25.12 | MIT |
| @esbuild/darwin-arm64 | 0.25.12 | MIT |
| @esbuild/darwin-x64 | 0.25.12 | MIT |
| @esbuild/freebsd-arm64 | 0.25.12 | MIT |
| @esbuild/freebsd-x64 | 0.25.12 | MIT |
| @esbuild/linux-arm | 0.25.12 | MIT |
| @esbuild/linux-arm64 | 0.25.12 | MIT |
| @esbuild/linux-ia32 | 0.25.12 | MIT |
| @esbuild/linux-loong64 | 0.25.12 | MIT |
| @esbuild/linux-mips64el | 0.25.12 | MIT |
| @esbuild/linux-ppc64 | 0.25.12 | MIT |
| @esbuild/linux-riscv64 | 0.25.12 | MIT |
| @esbuild/linux-s390x | 0.25.12 | MIT |
| @esbuild/linux-x64 | 0.25.12 | MIT |
| @esbuild/netbsd-arm64 | 0.25.12 | MIT |
| @esbuild/netbsd-x64 | 0.25.12 | MIT |
| @esbuild/openbsd-arm64 | 0.25.12 | MIT |
| @esbuild/openbsd-x64 | 0.25.12 | MIT |
| @esbuild/openharmony-arm64 | 0.25.12 | MIT |
| @esbuild/sunos-x64 | 0.25.12 | MIT |
| @esbuild/win32-arm64 | 0.25.12 | MIT |
| @esbuild/win32-ia32 | 0.25.12 | MIT |
| @esbuild/win32-x64 | 0.25.12 | MIT |
| @jridgewell/gen-mapping | 0.3.13 | MIT |
| @jridgewell/remapping | 2.3.5 | MIT |
| @jridgewell/resolve-uri | 3.1.3 | MIT |
| @jridgewell/sourcemap-codec | 1.6.0 | MIT |
| @jridgewell/trace-mapping | 0.3.31 | MIT |
| @rc-component/async-validator | 5.1.2 | MIT |
| @rc-component/color-picker | 2.0.1 | MIT |
| @rc-component/context | 1.4.0 | MIT |
| @rc-component/mini-decimal | 1.1.4 | MIT |
| @rc-component/mutate-observer | 1.1.0 | MIT |
| @rc-component/portal | 1.1.2 | MIT |
| @rc-component/qrcode | 1.1.3 | MIT |
| @rc-component/tour | 1.15.1 | MIT |
| @rc-component/trigger | 2.3.1 | MIT |
| @remix-run/router | 1.23.4 | MIT |
| @rolldown/pluginutils | 1.0.0-beta.27 | MIT |
| @rollup/rollup-android-arm-eabi | 4.70.2 | MIT |
| @rollup/rollup-android-arm64 | 4.70.2 | MIT |
| @rollup/rollup-android-x64 | 4.70.2 | MIT |
| @rollup/rollup-darwin-arm64 | 4.70.2 | MIT |
| @rollup/rollup-darwin-x64 | 4.70.2 | MIT |
| @rollup/rollup-freebsd-arm64 | 4.70.2 | MIT |
| @rollup/rollup-freebsd-x64 | 4.70.2 | MIT |
| @rollup/rollup-linux-arm-gnueabihf | 4.70.2 | MIT |
| @rollup/rollup-linux-arm-musleabihf | 4.70.2 | MIT |
| @rollup/rollup-linux-arm64-gnu | 4.70.2 | MIT |
| @rollup/rollup-linux-arm64-musl | 4.70.2 | MIT |
| @rollup/rollup-linux-loong64-gnu | 4.70.2 | MIT |
| @rollup/rollup-linux-loong64-musl | 4.70.2 | MIT |
| @rollup/rollup-linux-ppc64-gnu | 4.70.2 | MIT |
| @rollup/rollup-linux-ppc64-musl | 4.70.2 | MIT |
| @rollup/rollup-linux-riscv64-gnu | 4.70.2 | MIT |
| @rollup/rollup-linux-riscv64-musl | 4.70.2 | MIT |
| @rollup/rollup-linux-s390x-gnu | 4.70.2 | MIT |
| @rollup/rollup-linux-x64-gnu | 4.70.2 | MIT |
| @rollup/rollup-linux-x64-musl | 4.70.2 | MIT |
| @rollup/rollup-openbsd-x64 | 4.70.2 | MIT |
| @rollup/rollup-openharmony-arm64 | 4.70.2 | MIT |
| @rollup/rollup-win32-arm64-msvc | 4.70.2 | MIT |
| @rollup/rollup-win32-ia32-msvc | 4.70.2 | MIT |
| @rollup/rollup-win32-x64-gnu | 4.70.2 | MIT |
| @rollup/rollup-win32-x64-msvc | 4.70.2 | MIT |
| @types/babel__core | 7.20.5 | MIT |
| @types/babel__generator | 7.27.1 | MIT |
| @types/babel__template | 7.4.4 | MIT |
| @types/babel__traverse | 7.28.0 | MIT |
| @types/estree | 1.0.11 | MIT |
| @types/prop-types | 15.7.15 | MIT |
| @types/react | 18.3.32 | MIT |
| @types/react-dom | 18.3.7 | MIT |
| @vitejs/plugin-react | 4.7.0 | MIT |
| ansi-regex | 5.0.1 | MIT |
| ansi-styles | 4.3.0 | MIT |
| antd | 5.29.3 | MIT |
| baseline-browser-mapping | 2.11.43 | Apache-2.0 |
| browserslist | 4.29.6 | MIT |
| caniuse-lite | 1.0.30001832 | CC-BY-4.0 |
| chalk | 4.1.2 | MIT |
| classnames | 2.5.1 | MIT |
| cliui | 8.0.1 | ISC |
| color-convert | 2.0.1 | MIT |
| color-name | 1.1.4 | MIT |
| compute-scroll-into-view | 3.2.2 | MIT |
| concurrently | 9.2.5 | MIT |
| convert-source-map | 2.0.0 | MIT |
| copy-to-clipboard | 3.3.3 | MIT |
| csstype | 3.2.4 | MIT |
| dayjs | 1.11.23 | MIT |
| debug | 4.4.3 | MIT |
| electron-to-chromium | 1.5.505 | ISC |
| emoji-regex | 8.0.0 | MIT |
| esbuild | 0.25.12 | MIT |
| escalade | 3.2.0 | MIT |
| fastapi | 0.165.0 | MIT |
| fdir | 6.5.0 | MIT |
| fsevents | 2.3.3 | MIT |
| gensync | 1.0.0-beta.2 | MIT |
| get-caller-file | 2.0.5 | ISC |
| has-flag | 4.0.0 | MIT |
| httpx | 0.29.0 | BSD-3-Clause |
| is-fullwidth-code-point | 3.0.0 | MIT |
| js-tokens | 4.0.0 | MIT |
| jsesc | 3.1.0 | MIT |
| json2mq | 0.2.0 | MIT |
| json5 | 2.2.3 | MIT |
| loose-envify | 1.4.0 | MIT |
| lru-cache | 5.1.1 | ISC |
| ms | 2.1.3 | MIT |
| nanoid | 3.3.20 | MIT |
| node-releases | 2.0.68 | MIT |
| picocolors | 1.1.1 | ISC |
| picomatch | 4.0.7 | MIT |
| postcss | 8.5.34 | MIT |
| prometheus-client | 0.21.1 | Apache-2.0 |
| pytest | 9.2.0 | MIT |
| rc-cascader | 3.34.0 | MIT |
| rc-checkbox | 3.5.0 | MIT |
| rc-collapse | 3.9.0 | MIT |
| rc-dialog | 9.6.0 | MIT |
| rc-drawer | 7.3.0 | MIT |
| rc-dropdown | 4.2.1 | MIT |
| rc-field-form | 2.7.1 | MIT |
| rc-image | 7.12.0 | MIT |
| rc-input | 1.8.0 | MIT |
| rc-input-number | 9.5.0 | MIT |
| rc-mentions | 2.20.0 | MIT |
| rc-menu | 9.16.1 | MIT |
| rc-motion | 2.9.5 | MIT |
| rc-notification | 5.6.4 | MIT |
| rc-overflow | 1.5.0 | MIT |
| rc-pagination | 5.1.0 | MIT |
| rc-picker | 4.11.3 | MIT |
| rc-progress | 4.0.0 | MIT |
| rc-rate | 2.13.1 | MIT |
| rc-resize-observer | 1.4.3 | MIT |
| rc-segmented | 2.7.1 | MIT |
| rc-select | 14.16.8 | MIT |
| rc-slider | 11.1.9 | MIT |
| rc-steps | 6.0.1 | MIT |
| rc-switch | 4.1.0 | MIT |
| rc-table | 7.54.0 | MIT |
| rc-tabs | 15.7.0 | MIT |
| rc-textarea | 1.10.2 | MIT |
| rc-tooltip | 6.4.0 | MIT |
| rc-tree | 5.13.1 | MIT |
| rc-tree-select | 5.27.0 | MIT |
| rc-upload | 4.11.0 | MIT |
| rc-util | 5.44.4 | MIT |
| rc-virtual-list | 3.19.2 | MIT |
| react | 18.3.1 | MIT |
| react-dom | 18.3.1 | MIT |
| react-is | 18.3.1 | MIT |
| react-refresh | 0.17.0 | MIT |
| react-router | 6.30.6 | MIT |
| react-router-dom | 6.30.6 | MIT |
| require-directory | 2.1.1 | MIT |
| resize-observer-polyfill | 1.5.1 | MIT |
| rollup | 4.70.2 | MIT |
| rxjs | 7.8.2 | Apache-2.0 |
| scheduler | 0.23.2 | MIT |
| scroll-into-view-if-needed | 3.2.1 | MIT |
| semver | 6.3.2 | ISC |
| semver | 6.3.2 | ISC |
| shell-quote | 1.12.0 | MIT |
| source-map-js | 1.3.0 | BSD-3-Clause |
| string-convert | 0.2.1 | MIT |
| string-width | 4.2.3 | MIT |
| strip-ansi | 6.0.1 | MIT |
| stylis | 4.4.0 | MIT |
| supports-color | 7.2.0 | MIT |
| supports-color | 8.1.1 | MIT |
| throttle-debounce | 5.0.2 | MIT |
| tinyglobby | 0.2.17 | MIT |
| toggle-selection | 1.0.6 | MIT |
| tree-kill | 1.2.2 | MIT |
| tslib | 2.9.1 | 0BSD |
| typescript | 5.9.3 | Apache-2.0 |
| update-browserslist-db | 1.4.0 | MIT |
| uvicorn | 0.55.0 | BSD-3-Clause |
| vite | 6.4.6 | MIT |
| wrap-ansi | 7.0.0 | MIT |
| y18n | 5.0.8 | ISC |
| yallist | 3.1.1 | ISC |
| yargs | 17.7.2 | MIT |
| yargs-parser | 21.1.1 | ISC |

**结论**：当前依赖清单中未发现 AGPL/SSPL 等禁止类许可证。
