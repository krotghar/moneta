import Foundation
import os

/// Marks for the measurements of the start: from the birth of the process to the first rows of the feed.
enum Launch {
    private static let log = Logger(subsystem: "app.moneta", category: "launch")
    private static var done = false

    static func firstRows() {
        guard !done else { return }
        done = true
        var info = kinfo_proc()
        var size = MemoryLayout<kinfo_proc>.stride
        var name: [Int32] = [CTL_KERN, KERN_PROC, KERN_PROC_PID, getpid()]
        guard sysctl(&name, 4, &info, &size, nil, 0) == 0 else { return }
        let started = info.kp_proc.p_starttime
        let seconds = Date().timeIntervalSince1970 - (Double(started.tv_sec) + Double(started.tv_usec) / 1_000_000)
        log.notice("first rows after \(Int(seconds * 1000), privacy: .public) ms")
    }
}
