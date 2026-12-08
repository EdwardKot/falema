import SwiftUI

struct UpdateWindowView: View {
    let updater: AppUpdateSession

    private var appName: String {
        Bundle.main.object(forInfoDictionaryKey: "CFBundleDisplayName") as? String
            ?? ProcessInfo.processInfo.processName
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack(alignment: .firstTextBaseline) {
                Text("\(appName) 更新")
                    .font(.headline)
                Spacer()
                Text("v\(updater.currentVersion) (\(updater.currentBuild))")
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .monospacedDigit()
            }

            Divider()

            content

            Divider()

            HStack {
                Text("仅在手动点击时联网检查 GitHub Releases")
                    .font(.caption2)
                    .foregroundStyle(.tertiary)
                Spacer()
                Button("前往 Releases") {
                    updater.openReleasePage(ReleaseUpdateSelector.releasesPageURL)
                }
                .buttonStyle(.link)
                .font(.caption)
            }
        }
        .padding(18)
        .frame(width: 400)
    }

    @ViewBuilder
    private var content: some View {
        switch updater.state {
        case .idle:
            VStack(alignment: .leading, spacing: 10) {
                Text("点击下方按钮检查 GitHub 上是否有新的 macOS 版本。")
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
                Button("检查更新") {
                    updater.checkForUpdates()
                }
                .buttonStyle(.borderedProminent)
            }

        case .checking:
            HStack(spacing: 10) {
                ProgressView()
                    .controlSize(.small)
                Text("正在连接 GitHub 检查最新版本…")
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
                Spacer()
                Button("取消") {
                    updater.cancel()
                }
            }

        case let .upToDate(latestTag):
            VStack(alignment: .leading, spacing: 10) {
                let suffix = latestTag.map { "（\($0)）" } ?? ""
                Label("当前已是最新版本\(suffix)", systemImage: "checkmark.circle.fill")
                    .font(.subheadline)
                    .foregroundStyle(.green)
                Button("重新检查") {
                    updater.checkForUpdates()
                }
            }

        case let .updateAvailable(candidate):
            VStack(alignment: .leading, spacing: 10) {
                let sizeText = candidate.dmgSizeBytes > 0
                    ? " · \(ByteCountFormatter.string(fromByteCount: candidate.dmgSizeBytes, countStyle: .file))"
                    : ""
                Text("发现新版本 v\(candidate.version.description)\(sizeText)")
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(.tint)

                if !candidate.releaseNotes.isEmpty {
                    ScrollView {
                        Text(candidate.releaseNotes)
                            .font(.caption)
                            .foregroundStyle(.secondary)
                            .frame(maxWidth: .infinity, alignment: .leading)
                    }
                    .frame(maxHeight: 110)
                    .padding(8)
                    .background(.quaternary.opacity(0.5), in: RoundedRectangle(cornerRadius: 6))
                }

                HStack {
                    Button("用浏览器下载安装包") {
                        updater.downloadInBrowser(candidate)
                    }
                    .buttonStyle(.borderedProminent)

                    Button("浏览器打开") {
                        updater.openReleasePage(candidate.htmlURL)
                    }
                }
            }

        case let .handedToBrowser(candidate):
            VStack(alignment: .leading, spacing: 10) {
                Label("已在浏览器中开始下载 \(candidate.dmgName)", systemImage: "arrow.down.circle.fill")
                    .font(.subheadline)
                    .foregroundStyle(.green)
                Text("下载完成后打开它，把「\(appName)」拖进「应用程序」替换旧版，然后退出当前版本再打开新版。")
                    .font(.caption)
                    .foregroundStyle(.secondary)
                Text("若提示无法验证开发者，到「系统设置 → 隐私与安全性」点「仍要打开」。")
                    .font(.caption)
                    .foregroundStyle(.secondary)
                HStack {
                    Button("再次下载") {
                        updater.downloadInBrowser(candidate)
                    }
                    Button("打开发布页") {
                        updater.openReleasePage(candidate.htmlURL)
                    }
                }
            }

        case let .error(message, fallbackURL):
            VStack(alignment: .leading, spacing: 10) {
                Label(message, systemImage: "exclamationmark.triangle.fill")
                    .font(.subheadline)
                    .foregroundStyle(.orange)
                HStack {
                    Button("重试") {
                        updater.checkForUpdates()
                    }
                    Button("在浏览器打开") {
                        updater.openReleasePage(fallbackURL)
                    }
                }
            }
        }
    }
}
