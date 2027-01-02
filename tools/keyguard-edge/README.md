# Edge Android 与 Keyguard 兼容性验证

本目录是独立实验工具，不随 HyperRefine APK 发布。没有密码库客户端、转发服务或系统 Hook。只在隔离的测试用户、测试浏览器配置和空白测试库使用，禁止导入生产数据。

## 架构决策

按 [r20261228](https://github.com/AChep/keyguard-app/releases/tag/r20261228) 对应提交 04285ae5318ffac86b862e5ec102dabdd957f672 核对。使用者安装的商店版不一定等于该版本。

- [扩展构建配置](https://github.com/AChep/keyguard-app/blob/r20261228/browserExtension/wxt.config.ts) 与 [站点范围](https://github.com/AChep/keyguard-app/blob/r20261228/browserExtension/src/lib/options/siteAccess.ts) 公开。Chromium MV3 使用后台 worker、nativeMessaging、storage、activeTab、scripting、clipboardWrite、offscreen、favicon、tabs，另有可选 privacy，以及 HTTP/HTTPS 站点访问。源码公开不代表商店包已做一致性验证。
- [设置源码](https://github.com/AChep/keyguard-app/blob/r20261228/browserExtension/entrypoints/options/App.svelte) 和 [官方配对指南](https://keyguard.dev/docs/browser-extension/) 提供 Browser connector 和 WebSocket 选择。桌面端需启用扩展、解锁并确认配对，WebSocket 需在客户端单独开放配对窗口，五分钟内完成。可在已配对浏览器列表移除授权。官方 Android 上未验证这些菜单。
- [端点定义](https://github.com/AChep/keyguard-app/blob/r20261228/browserExtension/src/lib/transport/endpoint.ts) 区分本机桌面连接与手机中继。[设置平台限制](https://github.com/AChep/keyguard-app/blob/r20261228/common/src/commonMain/kotlin/com/artemchep/keyguard/feature/home/settings/component/SettingBrowserExtension.kt) 和 [桌面端服务注册](https://github.com/AChep/keyguard-app/blob/r20261228/common/src/desktopMain/kotlin/com/artemchep/keyguard/di/ApplicationBrowserExtensionModule.kt) 表明共享代码存在不代表 Android 提供接收端。desktopBrowserHost 属于桌面连接路径。Use phone 要经过官方中继、扫码、验证码和手机确认，同机纯本地不适用。
- [Android 清单](https://github.com/AChep/keyguard-app/blob/r20261228/common/src/androidMain/AndroidManifest.xml) 声明 AutofillService 和 CredentialProviderService。[Android 自动填充集成](https://github.com/AChep/keyguard-app/blob/r20261228/common/src/androidMain/kotlin/com/artemchep/keyguard/feature/home/settings/component/BrowserAutofillIntegration.kt) 明确列出 Edge 稳定版 com.microsoft.emmx。浏览器提供的第三方填充状态不可读时为未知。androidLibAutofill 承担表单解析，common 的 androidMain 提供平台服务。Android IPC 中的 SSH、OpenPGP 接口不能当作浏览器密码接口。
- [微软 API 清单](https://learn.microsoft.com/en-us/microsoft-edge/extensions-chromium/developer-guide/api-support) 列出了 Android runtime、scripting、storage、tabs。不能据此推断 nativeMessaging、offscreen、官方扩展后台存活或触屏弹窗已兼容。

|方案|可行性与覆盖|安全与更新|成本和耗电|操作|
|---|---|---|---|---|
|A 官方手机确认|支持跨设备，未证明同机|保留官方确认，但依赖外部中继|代码成本低，需网络|扫码确认，不采用|
|B 直接配对|桌面完整，Android 缺受支持接收端|跟随官方版本|无可用实现，耗电未知|等待上游|
|C 独立组件|可做能力诊断，不能代授权|不接触凭据，维护低|按需唤醒，无轮询|手动打开探针|
|D LSPosed|尚无证据说明有可修正的非敏感界面缺陷|侵入浏览器增加风险，维护高|未实现，耗电未知|不申请作用域|
|E 系统填充|当前首选，覆盖取决于 Edge 提供的字段与网站信息|沿用官方客户端及系统授权|开发成本低，无新增后台进程|检查两级设置|

HyperRefine 通过 HookEntryRegistry、BaseLoad、HookPrefs 和 FeatureCatalog 接入功能。诊断工具无需目标进程注册、偏好、重启菜单或额外权限。现阶段不增加 Miuix 占位开关，不修改现有系统填充、签名、服务端或发布配置。

## 原生路径

在隔离环境中先确认 Android 默认填充服务是 Keyguard。在 Keyguard 设置 → 自动填充中检查 Edge。若显示已禁用，按[官方指引](https://keyguard.dev/docs/autofill/)进入 Edge 选择第三方填充并手动重新打开浏览器。无此项记为未知。对照锁定和解锁时的建议，锁定时部分匹配方式受限。检查测试条目的 URL 规则，避免放宽全局匹配。漏填时可单独验证[官方键盘](https://keyguard.dev/docs/autofill-keyboard/)，使用前核对目标站点。

## 本地测试

1. 在本目录用 Node 22+ 执行 `node --test test.mjs`。不需要安装依赖。
2. 在测试浏览器所在设备执行 `node forms.mjs`，访问 http://127.0.0.1:18764/ 。只监听本机，不要映射到校园网或公网。电脑上的回环地址不能直接给手机访问。手机无本地 Node 环境时跳过。结束按 Ctrl+C。
3. 仅在隔离测试库手动建立 alice@example.invalid 和 bob@example.invalid 两个虚构条目，匹配测试地址。勿使用真实验证码或生产服务。页面无脚本，不读取字段，表单无 name，导航不提交字段值。跨站页用 localhost 嵌入，与 127.0.0.1 不同站点。HTTP 回环测试不证明 HTTPS 站点行为，模拟导航也不能证明真实登录成功后的保存机制。
4. 若浏览器支持本地扩展，在独立测试配置加载 probe 目录，点击扩展，切换标签及恢复前台后再次测试。若不支持，标记未测。探针没有网页权限，不加载官方扩展、不连接客户端。显示未暴露也可能源于未声明权限。禁止据此判定官方扩展缺少相同接口。打包时 manifest.json 必须位于 ZIP 根目录。

## 验收记录

Windows Edge 159.0.4402.78 隔离配置实测六条页面导航和探针后台往返通过。仅用虚构字符串模拟输入。下表全部 Android 场景均待测，包括 Android 16、HyperOS 3、稳定版 Edge 和 Keyguard 具体组合。

|编号|场景与验收要求|
|---|---|
|01–03|无模块时其他应用填充正常。未安装客户端时不报成功。客户端未运行时由系统调度。|
|04–05|锁库按官方策略解锁。取消后不填充。|
|06–09|登录、分步登录、用户确认的 TOTP、双账号选择。核对站点及选择的条目。|
|10–11|注册与修改密码。分别记录是否出现生成、保存和更新提示。真实保存须另用隔离 HTTPS 测试站点确认。|
|12–13|不同站点 iframe 和切换标签页时不串填、不继承错误授权。|
|14–16|后台恢复、锁屏解锁、客户端升级后重查状态和匹配。|
|17–18|无网络和关闭测试工具后检查浏览及系统填充，确认不依赖探针。|
|19–20|若上游支持配对，再查撤销及拒绝未授权调用。当前没有 Android 直连，不能标通过。|

每次升级只记录测试版本、系统、场景编号及通过或失败。不要保存页面内容、截图中的凭据、授权码或完整日志。复核平台限制、扩展权限和端点，只有出现官方支持的同机授权入口后才评估接入。退回时移除探针并停止本地测试服务即可。
