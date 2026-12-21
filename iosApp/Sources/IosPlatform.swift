import Foundation
import UIKit
import AVFoundation
import Speech
import UniformTypeIdentifiers
import shared

final class IosNativeImpl: NSObject, IosNative, UIDocumentPickerDelegate {
    private var audioEngine: AVAudioEngine?
    private var speechRecognizer: SFSpeechRecognizer?
    private var recognitionRequest: SFSpeechAudioBufferRecognitionRequest?
    private var recognitionTask: SFSpeechRecognitionTask?
    private var speechAuthorized = false
    private var pickedFiles: [String: String] = [:]

    private func topViewController() -> UIViewController? {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        let window = scenes.flatMap { $0.windows }.first(where: { $0.isKeyWindow }) ?? scenes.first?.windows.first
        var top = window?.rootViewController
        while let presented = top?.presentedViewController { top = presented }
        return top
    }

    func toast(msg: String) {
        DispatchQueue.main.async {
            guard let vc = self.topViewController() else { return }
            let alert = UIAlertController(title: "厂区收支台账", message: msg, preferredStyle: .alert)
            vc.present(alert, animated: true)
            DispatchQueue.main.asyncAfter(deadline: .now() + 1.6) { alert.dismiss(animated: true) }
        }
    }

    func postToMain(block: @escaping () -> Void) {
        DispatchQueue.main.async { block() }
    }

    func filesDir() -> String {
        let fm = FileManager.default
        let base = fm.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        let dir = base.appendingPathComponent("FactoryLedger", isDirectory: true)
        try? fm.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir.path
    }

    // MARK: - 录音（iOS 端语音走系统听写，这里仅提供最小录音实现）
    func audioStart() -> Bool { return false }

    func audioStop() -> KotlinFloatArray {
        return KotlinFloatArray(size: 0)
    }

    func hasMicPermission() -> Bool {
        return AVAudioSession.sharedInstance().recordPermission == .granted
    }

    func requestMicPermission() {
        AVAudioSession.sharedInstance().requestRecordPermission { granted in
            DispatchQueue.main.async { IosPlatformKt.iosMicResult(granted: granted) }
        }
    }

    // MARK: - 系统听写
    func systemAsrAvailable() -> Bool {
        return SFSpeechRecognizer(locale: Locale(identifier: "zh-CN")) != nil
    }

    func systemAsrStart() {
        if speechAuthorized {
            DispatchQueue.main.async { self.beginRecognition() }
            return
        }
        SFSpeechRecognizer.requestAuthorization { status in
            DispatchQueue.main.async {
                if status == .authorized {
                    self.speechAuthorized = true
                    self.beginRecognition()
                } else {
                    IosPlatformKt.iosAsrResult(text: nil, error: "系统听写未授权：请在系统设置中允许语音识别与麦克风")
                }
            }
        }
    }

    private func beginRecognition() {
        cleanupAudio()
        guard let rec = SFSpeechRecognizer(locale: Locale(identifier: "zh-CN")) else {
            IosPlatformKt.iosAsrResult(text: nil, error: "系统听写不可用，请改用键盘输入")
            return
        }
        speechRecognizer = rec
        let request = SFSpeechAudioBufferRecognitionRequest()
        request.shouldReportPartialResults = false
        request.requiresOnDeviceRecognition = rec.supportsOnDeviceRecognition && false
        recognitionRequest = request
        let engine = AVAudioEngine()
        audioEngine = engine
        let input = engine.inputNode
        let fmt = input.outputFormat(forBus: 0)
        do {
            let session = AVAudioSession.sharedInstance()
            try session.setCategory(.record, mode: .measurement, options: .duckOthers)
            try session.setActive(true, options: .notifyOthersOnDeactivation)
            input.removeTap(onBus: 0)
            input.installTap(onBus: 0, bufferSize: 1024, format: fmt) { buffer, _ in
                request.append(buffer)
            }
            engine.prepare()
            try engine.start()
        } catch {
            cleanupAudio()
            IosPlatformKt.iosAsrResult(text: nil, error: "无法开始听写：\(error.localizedDescription)")
            return
        }
        var delivered = false
        recognitionTask = rec.recognitionTask(with: request) { result, error in
            if delivered { return }
            if let result = result {
                delivered = true
                let text = result.bestTranscription.formattedString
                DispatchQueue.main.async {
                    self.cleanupAudio()
                    IosPlatformKt.iosAsrResult(text: text, error: nil)
                }
            } else if let error = error {
                delivered = true
                DispatchQueue.main.async {
                    self.cleanupAudio()
                    IosPlatformKt.iosAsrResult(text: nil, error: "听写失败：\(error.localizedDescription)")
                }
            }
        }
    }

    func systemAsrStop() {
        recognitionRequest?.endAudio()
    }

    func systemAsrCancel() {
        recognitionTask?.cancel()
        cleanupAudio()
    }

    private func cleanupAudio() {
        if let engine = audioEngine {
            engine.inputNode.removeTap(onBus: 0)
            engine.stop()
        }
        audioEngine = nil
        recognitionTask = nil
        recognitionRequest = nil
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
    }

    // MARK: - 文件选择 / 保存
    func pickFile() {
        DispatchQueue.main.async {
            guard let vc = self.topViewController() else { IosPlatformKt.iosPickedCancel(); return }
            let picker = UIDocumentPickerViewController(forOpeningContentTypes: [UTType.item], asCopy: true)
            picker.delegate = self
            picker.allowsMultipleSelection = false
            vc.present(picker, animated: true)
        }
    }

    func documentPicker(_ controller: UIDocumentPickerViewController, didPickDocumentsAt urls: [URL]) {
        guard let url = urls.first else { IosPlatformKt.iosPickedCancel(); return }
        DispatchQueue.global(qos: .userInitiated).async {
            do {
                let data = try Data(contentsOf: url)
                let name = url.lastPathComponent
                let mime = url.pathExtension.lowercased() == "json" ? "application/json" : (url.pathExtension.lowercased() == "csv" ? "text/csv" : "application/octet-stream")
                DispatchQueue.main.async {
                    IosPlatformKt.iosPicked(name: name, mime: mime, base64: data.base64EncodedString())
                }
            } catch {
                DispatchQueue.main.async { IosPlatformKt.iosPickedCancel() }
            }
        }
    }

    func documentPickerWasCancelled(_ controller: UIDocumentPickerViewController) {
        IosPlatformKt.iosPickedCancel()
    }

    func saveFile(fileName: String, mime: String, base64: String) {
        let data = Data(base64Encoded: base64) ?? Data()
        let url = FileManager.default.temporaryDirectory.appendingPathComponent(fileName)
        do {
            try data.write(to: url)
        } catch {
            IosPlatformKt.iosSaveResult(ok: false)
            return
        }
        DispatchQueue.main.async {
            guard let vc = self.topViewController() else { IosPlatformKt.iosSaveResult(ok: false); return }
            let share = UIActivityViewController(activityItems: [url], applicationActivities: nil)
            vc.present(share, animated: true)
            IosPlatformKt.iosSaveResult(ok: true)
        }
    }

    // MARK: - 网络（局域网对账客户端）
    func http(method: String, url: String, headers: [String: String], body: String?, connectTimeoutMs: Int32, readTimeoutMs: Int32) -> HttpResult {
        guard let u = URL(string: url) else {
            return HttpResult(code: -1, bodyText: "bad url", headers: [:])
        }
        var req = URLRequest(url: u)
        req.httpMethod = method
        req.timeoutInterval = Double(max(readTimeoutMs, connectTimeoutMs)) / 1000.0
        for (k, v) in headers { req.setValue(v, forHTTPHeaderField: k) }
        if let body = body {
            req.httpBody = body.data(using: .utf8)
            req.setValue("application/json; charset=utf-8", forHTTPHeaderField: "Content-Type")
        }
        let sem = DispatchSemaphore(value: 0)
        var result = HttpResult(code: -1, bodyText: "network error", headers: [:])
        var stored: HttpResult?
        let task = URLSession.shared.dataTask(with: req) { data, response, _ in
            let code = (response as? HTTPURLResponse)?.statusCode ?? -1
            let text = data.flatMap { String(data: $0, encoding: .utf8) } ?? ""
            stored = HttpResult(code: Int32(code), bodyText: text, headers: [:])
            sem.signal()
        }
        task.resume()
        _ = sem.wait(timeout: .now() + Double(max(readTimeoutMs, connectTimeoutMs)) / 1000.0 + 3.0)
        if let s = stored { result = s }
        return result
    }

    // MARK: - 局域网地址
    func localIps() -> [String] {
        var out: [String] = []
        var ifaddr: UnsafeMutablePointer<ifaddrs>?
        guard getifaddrs(&ifaddr) == 0, let first = ifaddr else { return out }
        var ptr: UnsafeMutablePointer<ifaddrs>? = first
        while let cur = ptr {
            let flags = Int32(cur.pointee.ifa_flags)
            if (flags & IFF_UP) != 0 && (flags & IFF_LOOPBACK) == 0 {
                if let sa = cur.pointee.ifa_addr, sa.pointee.sa_family == UInt8(AF_INET) {
                    var host = [CChar](repeating: 0, count: Int(NI_MAXHOST))
                    if getnameinfo(sa, socklen_t(sa.pointee.sa_len), &host, socklen_t(host.count), nil, 0, NI_NUMERICHOST) == 0 {
                        out.append(String(cString: host))
                    }
                }
            }
            ptr = cur.pointee.ifa_next
        }
        freeifaddrs(ifaddr)
        return out
    }
}
