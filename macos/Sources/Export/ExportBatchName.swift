import Foundation

enum ExportBatchName {
    static func make(at date: Date = .now, id: UUID = UUID()) -> String {
        let format = DateFormatter()
        format.locale = Locale(identifier: "en_US_POSIX")
        format.timeZone = .gmt
        format.dateFormat = "yyyyMMdd-HHmmss-SSS"
        return "\(format.string(from: date))-\(id.uuidString.replacingOccurrences(of: "-", with: "").lowercased())"
    }
}
