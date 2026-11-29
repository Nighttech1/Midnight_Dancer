import SwiftUI

/// Choreography vault hub — open editor via Shared stack.
struct KineticVaultView: View {
    let snapshot: ChoreographyFeatureSnapshot
    var onSearch: (String) -> Void
    var onFilter: (String?) -> Void
    var onSort: (Bool) -> Void
    var onCreate: () -> Void
    var onDismissCreationMessage: () -> Void
    var onOpen: (String) -> Void
    var onDelete: (String) -> Void

    @State private var pendingDeletion: CatalogDeletion?

    var body: some View {
        ZStack {
            MdNeonAtmosphere(accent: MdColor.neonMagenta)
            VStack(spacing: 0) {
                MdCatalogAction(title: "Создать хореографию", action: onCreate)
                    .accessibilityIdentifier("choreo.add")
                    .padding(.horizontal, MdChrome.contentHorizontalPadding)
                    .padding(.top, 8)

                if let message = snapshot.creationBlockedMessage {
                    HStack(alignment: .top, spacing: 12) {
                        Text(message)
                            .font(MdType.bodyMedium)
                            .foregroundStyle(MdColor.textPrimary)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .accessibilityIdentifier("choreo.creation-message")
                        Button("Закрыть", action: onDismissCreationMessage)
                            .foregroundStyle(MdColor.neonOrange)
                    }
                    .padding(12)
                    .background(MdColor.surfaceElevated, in: RoundedRectangle(cornerRadius: 12))
                    .padding(.horizontal, MdChrome.contentHorizontalPadding)
                    .padding(.top, 8)
                }

                MdCatalogToolbar(
                    prefix: "choreo", searchPlaceholder: "Поиск хореографий…", query: snapshot.searchQuery,
                    tags: snapshot.tags, selectedTag: snapshot.selectedTag,
                    alphabetical: snapshot.sortAlphabetically,
                    onSearch: onSearch, onFilter: onFilter, onSort: onSort
                )

                ScrollView {
                    LazyVStack(spacing: 10) {
                        if snapshot.items.isEmpty {
                            Text("Нет хореографий по фильтру")
                                .font(MdType.brandedBody)
                                .foregroundStyle(MdColor.textSecondary)
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .padding(.vertical, 16)
                        }
                        ForEach(snapshot.items) { item in
                            choreographyCard(item)
                        }
                    }
                    .padding(.horizontal, MdChrome.contentHorizontalPadding)
                    .padding(.bottom, 96)
                }
            }
        }
        .catalogDeletionAlert("Удалить хореографию?", pending: $pendingDeletion, message: { title in
            "Комбинация «\(title)» и её настройки отработки будут удалены. Исходные элементы и музыка останутся в каталоге."
        }, delete: onDelete)
    }

    private func choreographyCard(_ item: VaultItemSnapshot) -> some View {
        HStack(spacing: 4) {
            Button {
                onOpen(item.id)
                MdHaptics.perform(.mediumImpact)
            } label: {
                VStack(alignment: .leading, spacing: 6) {
                    Text(item.title)
                        .font(MdType.bodyLarge.weight(.semibold))
                        .foregroundStyle(MdColor.textPrimary)
                        .lineLimit(2)
                    HStack {
                        Text("\(item.style) · \(item.trackName) · \(item.durationLabel)")
                            .font(.system(size: 12))
                            .foregroundStyle(MdColor.textSecondary)
                            .lineLimit(1)
                        Spacer(minLength: 2)
                        if !item.tag.isEmpty {
                            Text(item.tag)
                                .font(.system(size: 11, weight: .semibold))
                                .foregroundStyle(MdColor.neonOrange)
                                .lineLimit(1)
                        }
                    }
                }
                .padding(.vertical, 12)
                .frame(maxWidth: .infinity, alignment: .leading)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            CatalogTrashButton(title: item.title, accessibilityID: "choreo.delete.\(item.id)") {
                pendingDeletion = CatalogDeletion(id: item.id, title: item.title)
            }
        }
        .padding(.leading, 14)
        .padding(.trailing, 4)
        .background(MdColor.surfaceElevated, in: RoundedRectangle(cornerRadius: 14))
        .overlay {
            RoundedRectangle(cornerRadius: 14)
                .strokeBorder(MdColor.surfaceBorder)
                .allowsHitTesting(false)
        }
    }
}
