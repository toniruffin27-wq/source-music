import SwiftUI

/// Gold-trimmed rounded code pad (same layout as the SourceBots / Great Source lock).
struct LockView: View {
    let gate: LockGate
    let onUnlocked: () -> Void
    @State private var entry = ""
    @State private var status = ""
    @State private var shake: CGFloat = 0

    private let keys = ["1", "2", "3", "4", "5", "6", "7", "8", "9", "C", "0", "<"]

    var body: some View {
        ZStack {
            Sm.sky.ignoresSafeArea()
            ScrollView {
                VStack(spacing: 14) {
                    Text("Source Music")
                        .font(.system(size: 40, weight: .light))
                        .foregroundColor(Sm.icon)
                        .padding(.top, 24)
                    VStack(spacing: 10) {
                        Text("Enter your code").font(.system(size: 18)).foregroundColor(Sm.lockTitle)
                        HStack(spacing: 14) {
                            ForEach(0..<LockGate.codeLength, id: \.self) { i in
                                Circle()
                                    .fill(i < entry.count ? Sm.gold : Sm.gold.opacity(0.18))
                                    .frame(width: 16, height: 16)
                                    .goldTrim(Circle(), width: 1)
                            }
                        }
                        .frame(height: 28)
                        .accessibilityElement(children: .ignore)
                        .accessibilityLabel("\(entry.count) digits entered")
                        .accessibilityIdentifier("lock_dots")
                        Text(status.isEmpty ? " " : status)
                            .font(.system(size: 15))
                            .foregroundColor(Sm.lockError)
                            .accessibilityIdentifier("lock_status")
                        VStack(spacing: 14) {
                            ForEach(0..<4, id: \.self) { r in
                                HStack(spacing: 18) {
                                    ForEach(0..<3, id: \.self) { c in
                                        keyButton(keys[r * 3 + c])
                                    }
                                }
                            }
                        }
                    }
                    .padding(.horizontal, 20)
                    .padding(.vertical, 18)
                    .background(RoundedRectangle(cornerRadius: 24).fill(LinearGradient(colors: [Sm.lockCardTop, Sm.lockCardBottom], startPoint: .top, endPoint: .bottom)))
                    .goldTrim(RoundedRectangle(cornerRadius: 24), width: 1)
                    .offset(x: shake)
                    Text("Private · on this device").font(.system(size: 12)).foregroundColor(Sm.textSoft)
                }
                .frame(maxWidth: .infinity)
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("lock_screen")
        .onAppear {
            let wait = gate.lockoutSecondsLeft()
            if wait > 0 { status = "Too many wrong tries. Wait \(wait) seconds." }
        }
    }

    private func keyButton(_ k: String) -> some View {
        let isFn = k == "C" || k == "<"
        return Button { press(k) } label: {
            Text(k == "<" ? "⌫" : (k == "C" ? "Clear" : k))
                .font(.system(size: k == "C" ? 16 : 26))
                .foregroundColor(isFn ? Sm.keyLabel : Sm.text)
                .frame(width: 72, height: 72)
                .background(Circle().fill(isFn ? AnyShapeStyle(Sm.lockCardBottom) : AnyShapeStyle(Sm.keyFill)))
                .goldTrim(Circle(), width: 1)
        }
        .buttonStyle(.plain)
        .accessibilityLabel(k == "<" ? "Delete last digit" : (k == "C" ? "Clear" : k))
        .accessibilityIdentifier("key_" + k)
    }

    private func press(_ k: String) {
        switch k {
        case "C": entry = ""
        case "<": if !entry.isEmpty { entry.removeLast() }
        default:
            guard entry.count < LockGate.codeLength else { return }
            entry += k
            guard entry.count == LockGate.codeLength else { return }
            let result = gate.submit(entry)
            entry = ""
            switch result {
            case .unlocked:
                status = ""
                onUnlocked()
            case .wrong(let left):
                status = "Wrong code. \(left) tries left."
                runShake()
            case .lockedOut(let secs):
                status = "Too many wrong tries. Wait \(secs) seconds."
                runShake()
            }
        }
    }

    private func runShake() {
        withAnimation(.default) { shake = 16 }
        withAnimation(.interpolatingSpring(stiffness: 600, damping: 8).delay(0.08)) { shake = 0 }
    }
}
