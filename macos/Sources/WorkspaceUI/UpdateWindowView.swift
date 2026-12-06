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
                    Button("下载并打开安装包") {
                        updater.downloadAndOpen(candidate)
                    }
                    .buttonStyle(.borderedProminent)

                    Button("浏览器打开") {
                        updater.openReleasePage(candidate.htmlURL)
                    }
                }
            }

        case let .downloading(candidate, written, total):
            VStack(alignment: .leading, spacing: 8) {
                let writtenText = ByteCountFormatter.string(fromByteCount: written, countStyle: .file)
                let totalText = total > 0
                    ? " / \(ByteCountFormatter.string(fromByteCount: total, countStyle: .file))"
                    : ""
                Text("正在下载 v\(candidate.version.description)（\(writtenText)\(totalText)）")
                    .font(.subheadline)
                    .monospacedDigit()

                if total > 0 {
                    ProgressView(value: Double(written), total: Double(total))
                } else {
                    ProgressView()
                }

                HStack {
                    Spacer()
                    Button("取消下载") {
                        updater.cancel()
                    }
                }
            }

        case let .verifying(candidate):
            HStack(spacing: 10) {
                ProgressView()
                    .controlSize(.small)
                Text("正在校验 v\(candidate.version.description) 安装包完整性…")
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
            }

        case let .ready(candidate, fileURL, verified):
            VStack(alignment: .leading, spacing: 10) {
                let verifyText = verified ? "SHA-256 校验通过" : "下载完成"
                Label("v\(candidate.version.description) 已打开（\(verifyText)）", systemImage: "checkmark.circle.fill")
                    .font(.subheadline)
                    .foregroundStyle(.green)
                Text("请在弹出的磁盘映像中将应用拖入「应用程序」完成替换。")
                    .font(.caption)
                    .foregroundStyle(.secondary)
                HStack {
                    Button("再次打开 DMG") {
                        updater.openDownloadedInstaller(fileURL)
                    }
                    .buttonStyle(.borderedProminent)
                    Button("重新检查") {
                        updater.checkForUpdates()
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
