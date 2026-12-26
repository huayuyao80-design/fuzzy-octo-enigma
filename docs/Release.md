# VideoLingo Live 0.5 发布与更新

## 安装与迁移

从 Release 仅下载 VideoLingoLive-V0.5.apk。系统会要求确认安装，请核对文件名、包名和 SHA-256。Android 10 及以上 ARM64。首次使用需要把内置模型解压到应用私有目录，请预留约 1 GB 空间。

V0.4 的调试证书没有可用的长期私钥。V0.5 使用独立包名 com.videolingo.live.next 与长期发布证书，旧版 com.videolingo.live 可继续保留。两个版本不能同时开启翻译。若需要迁移，先停止旧版，从旧版导出双语 SRT，在 0.5 选择「导入旧版 SRT」。旧版设置和模型仍在旧版沙箱，需在 0.5 重新选择悬浮窗设置、重新授权。本机历史最多 500 条，建议定期导出。仅导入可信 SRT。

## 签名与保护

签名私钥由项目所有者保管，别名为 videolingo。证书 SHA-256 为 `00575b2502026e619b6b6a3d968cb5286a1a6662a80af9a12a56f6ecca0fc596`。请将加密密钥文件和恢复口令分开保管，口令可放密码管理器。不要把密钥及口令加入仓库、Actions 日志或构建产物。私钥遗失后，通常不能继续覆盖安装这个包名。

## 后续构建

1. 保留 applicationId，递增 versionCode，更新 versionName 和界面。使用 .github/workflows/build.yml 生成 release 候选包。该流程包含固定的 Whisper 版本、模型下载校验、离线日中模型打包、单元测试、归档检查和对齐检查。
2. 从相同的 Actions 任务下载候选包，核对日志中的 SHA-256。使用来自 Google Maven 的 Apache-2.0 版 com.android.tools.build:apksig:8.9.2。使用 Java 21 在私有环境运行下列命令，按提示输入密钥口令。密钥路径只作示例。
3. 仅将公开的签名块、未签名和已签名文件摘要放入发布清单。清单仅适用于该次构建的精确字节。无法把另一次构建的 APK 当作同一个文件。
4. 发布任务使用同一份候选包与清单恢复签名，使用 SDK apksigner 独立核验签名和证书，确认包名和版本，发布新标签，重新下载核对。旧标签与安装包保持不变。

```sh
java -cp apksig.jar scripts/OfflineSign.java /private/VideoLingo-release.p12 candidate.apk signed.apk
python3 scripts/signature_delta.py diff candidate.apk signed.apk signature.json
python3 scripts/signature_delta.py apply candidate.apk replay.apk signature.json
cmp signed.apk replay.apk
```

应用内「检查更新」只读取指定 GitHub 仓库的 Releases，显示更新内容。安装前下载到私有缓存并校验 SHA-256、包名、versionCode、版本标签与签名证书。签名不匹配时拒绝安装。系统最终确认安装。首次可能需要按系统提示授权此应用安装软件，返回后再点「检查更新」会复用已校验的文件。
