# 第三方组件与数据说明

本项目是独立原型，与下列服务商无隶属、合作或背书关系。各组件的使用受其各自许可和服务条款约束。

## 地图渲染

- **Leaflet 1.9.4** — BSD-2-Clause License，© 2010–2024 Vladimir Agafonkin，© 2010–2011 CloudMade。
  - 随应用打包在 `app/src/main/assets/map/leaflet.js` 与 `leaflet.css`。
  - 许可全文：`app/src/main/assets/map/leaflet-LICENSE.txt`。
  - 项目主页：<https://leafletjs.com/>。

## 地图数据与路线服务

- **OpenStreetMap** — 地图数据 © OpenStreetMap contributors，采用 Open Database License (ODbL) 1.0。
  - 版权与许可：<https://www.openstreetmap.org/copyright>。
- **OSRM**（Open Source Routing Machine）— 路由引擎，BSD-2-Clause；本应用在未配置高德 Key 时调用公共演示服务器 `router.project-osrm.org`。
  - 项目主页：<https://project-osrm.org/>。
  - 公共演示服务不提供 SLA，仅用于开发和演示。
- **Nominatim** — OpenStreetMap 地理编码服务；公共实例的使用受其使用政策约束。
  - 使用政策：<https://operations.osmfoundation.org/policies/nominatim/>。
- **Photon**（Komoot）— 基于 OpenStreetMap 的搜索服务，作为 Nominatim 不可用时的回退。
  - 项目主页：<https://photon.komoot.io/>。
- **高德地图 / 高德开放平台** — Web 服务 API 与栅格底图。
  - 使用需遵守高德开放平台的开发者协议、Key 配额与底图使用条款。
  - 本应用不包含高德 Key；用户输入的 Web 服务 Key 保存在本机应用私有存储中。
  - 官网：<https://lbs.amap.com/>。

本应用使用的道路几何、地点名称、地图瓦片等数据的版权归各自权利人所有。正式产品上线前，请根据业务形态向相应服务商确认授权范围，或替换为官方 SDK/获得授权的服务。

## 演示数据

`app/src/main/assets/demo_shanghai.json` 的道路几何和转向指令由开发工具 `tools/generate_demo_routes.py` 从公共 OSRM 演示服务器获取（底层为 OpenStreetMap 数据）；路线用时、路况区间和红绿灯数量是固定示例值，并非实测或实时数据。

## 主要软件库

- AndroidX / Jetpack Compose / Material Components — Apache License 2.0
- Kotlin / kotlinx.coroutines — Apache License 2.0
- OkHttp — Apache License 2.0
- org.json（仅用于单元测试）— Public Domain / JSON License

各库的完整许可文本随其 Maven 构件分发，此处不再重复。
