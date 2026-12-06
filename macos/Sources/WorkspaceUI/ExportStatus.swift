import SwiftUI

struct ExportStatus: View {
    let export: ExportSession

    var body: some View {
        if let progress = export.progress {
            HStack(spacing: WorkspaceTokens.gap) {
                ProgressView("导出 JPEG", value: progress)
                Button("取消") { export.cancel() }
                    .controlSize(.small)
            }
            .padding(WorkspaceTokens.gap)
        } else if let message = export.message {
            HStack(spacing: WorkspaceTokens.gap) {
                Text(message).font(.caption).foregroundStyle(.secondary)
                Spacer()
                if export.canRetry {
                    Button("重试剩余页") { export.retry() }
                        .controlSize(.small)
                }
            }
            .padding(WorkspaceTokens.gap)
        }
    }
}
