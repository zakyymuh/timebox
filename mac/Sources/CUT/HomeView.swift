import SwiftUI
import CutCore

/// Drafts and templates, newest first, as rows of small tiles that scroll sideways.
struct HomeView: View {
    @Bindable var editor: Editor
    @State private var naming: Naming?

    private enum Naming: Identifiable {
        case draft(Draft)
        case template(Template)
        case templateFrom(Draft)
        var id: String {
            switch self {
            case let .draft(d): "d" + d.id
            case let .template(t): "t" + t.id
            case let .templateFrom(d): "f" + d.id
            }
        }
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 26) {
                HStack(alignment: .firstTextBaseline) {
                    Text("CUT").font(.system(size: 28, weight: .heavy))
                    Text("9:16 videos, cut on this Mac").foregroundStyle(Palette.muted)
                    Spacer()
                    Button { editor.importing = true } label: {
                        Label("New video", systemImage: "plus")
                            .font(.system(size: 13, weight: .semibold))
                            .padding(.horizontal, 14).padding(.vertical, 8)
                            .background(Palette.accent, in: Capsule())
                            .foregroundStyle(.white)
                    }
                    .buttonStyle(.plain)
                }

                section("Drafts", empty: "No drafts yet. Drop videos here or click New video.") {
                    ForEach(editor.drafts) { d in
                        DraftTile(editor: editor, draft: d)
                            .onTapGesture { editor.open(d) }
                            .contextMenu {
                                Button("Open") { editor.open(d) }
                                Button("Rename…") { naming = .draft(d) }
                                Button("Save as Template…") { naming = .templateFrom(d) }
                                Divider()
                                Button("Delete", role: .destructive) { editor.delete(d) }
                            }
                    }
                } isEmpty: { editor.drafts.isEmpty }

                section("Templates", empty: "Right-click a draft and choose Save as Template to reuse its text, caption style, overlay box look and music.") {
                    ForEach(editor.templates) { t in
                        TemplateTile(template: t)
                            .onTapGesture { editor.newFromTemplate(t) }
                            .contextMenu {
                                Button("Use") { editor.newFromTemplate(t) }
                                Button("Rename…") { naming = .template(t) }
                                Divider()
                                Button("Delete", role: .destructive) { editor.delete(t) }
                            }
                    }
                } isEmpty: { editor.templates.isEmpty }
            }
            .padding(28)
        }
        .sheet(item: $naming) { n in
            NameSheet(title: title(n), initial: initial(n)) { name in
                switch n {
                case let .draft(d): editor.rename(d, name)
                case let .template(t): editor.rename(t, name)
                case let .templateFrom(d): editor.saveTemplate(from: d, name: name)
                }
            }
        }
    }

    private func title(_ n: Naming) -> String {
        switch n {
        case .draft: "Rename draft"
        case .template: "Rename template"
        case .templateFrom: "Save as template"
        }
    }

    private func initial(_ n: Naming) -> String {
        switch n {
        case let .draft(d): d.name
        case let .template(t): t.name
        case let .templateFrom(d): d.name
        }
    }

    private func section<C: View>(_ title: String, empty: String, @ViewBuilder content: () -> C,
                                  isEmpty: () -> Bool) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            Text(title).font(.system(size: 15, weight: .bold))
            if isEmpty() {
                Text(empty).font(.system(size: 12)).foregroundStyle(Palette.muted)
                    .frame(maxWidth: .infinity, minHeight: 80, alignment: .leading)
            } else {
                ScrollView(.horizontal, showsIndicators: false) {
                    LazyHStack(alignment: .top, spacing: 12) { content() }
                        .padding(.vertical, 2)
                }
            }
        }
    }
}

private struct DraftTile: View {
    let editor: Editor
    let draft: Draft
    @State private var image: CGImage?

    var body: some View {
        VStack(alignment: .leading, spacing: 5) {
            ZStack {
                Palette.muted.opacity(0.25)
                if let image {
                    Image(decorative: image, scale: 1).resizable().aspectRatio(contentMode: .fill)
                } else {
                    Image(systemName: "film").font(.system(size: 22)).foregroundStyle(Palette.muted)
                }
            }
            .frame(width: 108, height: 192)
            .clipShape(RoundedRectangle(cornerRadius: 9))
            .overlay(alignment: .topTrailing) {
                if draft.exported {
                    Image(systemName: "checkmark.circle.fill").foregroundStyle(.white, Palette.accent).padding(6)
                }
            }
            Text(draft.name).font(.system(size: 12, weight: .semibold)).lineLimit(1).frame(width: 108, alignment: .leading)
            Text("\(draft.edit.clips.count) clips · \(clock(Timeline.totalMs(draft.edit.clips)))")
                .font(.system(size: 10)).foregroundStyle(Palette.muted)
        }
        .contentShape(Rectangle())
        .task(id: draft.updatedAt) { image = await editor.thumbnail(draft) }
    }
}

private struct TemplateTile: View {
    let template: Template

    var body: some View {
        VStack(alignment: .leading, spacing: 5) {
            ZStack {
                LinearGradient(colors: [Palette.ink, Palette.ink.opacity(0.75)], startPoint: .top, endPoint: .bottom)
                VStack(spacing: 4) {
                    ForEach(template.texts.prefix(3)) { t in
                        Text(t.text.isEmpty ? "Text" : t.text)
                            .font(Font(FontBook.font(t.font, weight: t.weight, size: 11)))
                            .foregroundStyle(Color(argb: t.color))
                            .lineLimit(2)
                            .multilineTextAlignment(.center)
                    }
                    if template.texts.isEmpty {
                        Image(systemName: "captions.bubble").font(.system(size: 22)).foregroundStyle(.white.opacity(0.7))
                    }
                }
                .padding(8)
            }
            .frame(width: 108, height: 192)
            .clipShape(RoundedRectangle(cornerRadius: 9))
            Text(template.name).font(.system(size: 12, weight: .semibold)).lineLimit(1).frame(width: 108, alignment: .leading)
            Text("\(template.texts.count) texts").font(.system(size: 10)).foregroundStyle(Palette.muted)
        }
        .contentShape(Rectangle())
    }
}

private struct NameSheet: View {
    let title: String
    let initial: String
    let done: (String) -> Void
    @State private var name = ""
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            Text(title).font(.headline)
            TextField("Name", text: $name)
                .textFieldStyle(.plain)
                .padding(8)
                .background(Color.white, in: RoundedRectangle(cornerRadius: 7))
                .overlay(RoundedRectangle(cornerRadius: 7).strokeBorder(Palette.muted.opacity(0.4)))
                .frame(width: 280)
                .onSubmit(save)
            HStack {
                Spacer()
                CardButton("Cancel") { dismiss() }.keyboardShortcut(.cancelAction)
                CardButton("Save", main: true, action: save).keyboardShortcut(.defaultAction)
            }
        }
        .padding(20)
        .background(Palette.surface)
        .foregroundStyle(Palette.ink)
        .onAppear { name = initial }
    }

    private func save() {
        done(name)
        dismiss()
    }
}
