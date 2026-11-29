import SwiftUI

struct CatalogDeletion {
    let id: String
    let title: String
}

struct CatalogTrashButton: View {
    let title: String
    let accessibilityID: String
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Image(systemName: "trash")
                .font(.system(size: 15, weight: .semibold))
                .foregroundStyle(MdColor.neonOrange)
                .frame(width: 44, height: 44)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel("Удалить \(title)")
        .accessibilityIdentifier(accessibilityID)
    }
}

extension View {
    func catalogDeletionAlert(
        _ title: String,
        pending: Binding<CatalogDeletion?>,
        message: @escaping (String) -> String,
        delete: @escaping (String) -> Void
    ) -> some View {
        alert(
            title,
            isPresented: Binding(
                get: { pending.wrappedValue != nil },
                set: { if !$0 { pending.wrappedValue = nil } }
            ),
            presenting: pending.wrappedValue
        ) { target in
            Button("Удалить", role: .destructive) { delete(target.id) }
            Button("Отмена", role: .cancel) {}
        } message: { target in
            Text(message(target.title))
        }
    }
}
