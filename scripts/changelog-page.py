import html
import os
import re
import sys

REPO = "https://github.com/nandhu-44/FocusGuard"
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


def link(target):
    if re.match(r"^[a-z]+:", target) or target.startswith("#"):
        return target
    return f"{REPO}/blob/main/{target}"


def inline(text):
    out = html.escape(text, quote=False)
    out = re.sub(r"\[([^\]]+)\]\(([^)\s]+)\)", lambda m: f'<a href="{html.escape(link(m.group(2)))}" target="_blank" rel="noopener noreferrer">{m.group(1)}</a>', out)
    out = re.sub(r"\*\*([^*]+)\*\*", r"<strong>\1</strong>", out)
    out = re.sub(r"`([^`]+)`", r"<code>\1</code>", out)
    return out


def releases(markdown):
    blocks = re.split(r"^## ", markdown, flags=re.M)[1:]
    for block in blocks:
        lines = block.strip("\n").split("\n")
        tag, _, title = lines[0].partition(":")
        yield tag.strip(), title.strip(), lines[1:]


def body_html(lines):
    out, in_list = [], False
    for raw in lines:
        line = raw.rstrip()
        if not line:
            continue
        date = re.fullmatch(r"_Released (.+)_", line)
        if date:
            continue
        if line.startswith("- "):
            if not in_list:
                out.append("          <ul>")
                in_list = True
            out.append(f"            <li>{inline(line[2:])}</li>")
            continue
        if in_list:
            out.append("          </ul>")
            in_list = False
        heading = re.fullmatch(r"#{3,6} (.+)", line)
        if heading:
            out.append(f"          <h3>{inline(heading.group(1))}</h3>")
        else:
            out.append(f"          <p>{inline(line)}</p>")
    if in_list:
        out.append("          </ul>")
    return "\n".join(out)


def release_date(lines):
    for line in lines:
        found = re.fullmatch(r"_Released (.+)_", line.strip())
        if found:
            return found.group(1)
    return None


def main():
    markdown = open(os.path.join(ROOT, "CHANGELOG.md"), encoding="utf-8").read()
    template = open(os.path.join(ROOT, "docs", "faq.html"), encoding="utf-8").read()
    published = os.environ.get("RELEASED_TAGS")
    released = set(published.split()) if published is not None else None
    articles = []
    for tag, title, lines in releases(markdown):
        anchor = tag.replace(".", "-")
        date = release_date(lines)
        live = released is None or tag in released
        if live:
            meta = f"Released {html.escape(date)}" if date else "Released"
            links = (
                f'          <p class="links"><a href="{REPO}/releases/download/{tag}/FocusGuard-{tag}.apk" target="_blank" rel="noopener noreferrer">FocusGuard-{tag}.apk</a>'
                f'<a href="{REPO}/releases/download/{tag}/SHA256SUMS.txt" target="_blank" rel="noopener noreferrer">SHA256SUMS.txt</a>'
                f'<a href="{REPO}/releases/tag/{tag}" target="_blank" rel="noopener noreferrer">Release page</a></p>'
            )
        else:
            meta = "Coming soon"
            links = ""
        articles.append(
            f'        <article class="release" id="{anchor}">\n'
            f"          <h2>{html.escape(tag)}: {inline(title)}</h2>\n"
            f'          <p class="meta">{meta}</p>\n'
            f"{body_html(lines)}\n"
            f"{links}\n"
            f"        </article>"
        )
    fingerprint = re.search(r'<code class="fingerprint">([0-9a-f]{64})</code>', open(os.path.join(ROOT, "docs", "start.html"), encoding="utf-8").read())
    if not fingerprint:
        sys.exit("No certificate fingerprint in docs/start.html")
    head_end = template.index('    <main id="main" class="wrap">')
    foot_start = template.index("    </main>")
    head = template[:head_end]
    head = head.replace("<title>FAQ · FocusGuard</title>", "<title>Changelog · FocusGuard</title>")
    description = "Every FocusGuard release, what changed in it, and the files to install and verify it."
    head = re.sub(r'<meta name="description" content="[^"]*">', f'<meta name="description" content="{description}">', head)
    head = re.sub(r'<meta property="og:description" content="[^"]*">', f'<meta property="og:description" content="{description}">', head)
    head = head.replace("https://nandhu-44.github.io/FocusGuard/faq.html", "https://nandhu-44.github.io/FocusGuard/changelog.html")
    head = head.replace('<meta property="og:title" content="FocusGuard FAQ">', '<meta property="og:title" content="FocusGuard changelog">')
    head = head.replace('<a href="faq.html" aria-current="page">FAQ</a>', '<a href="faq.html">FAQ</a>')
    page = (
        head
        + '    <main id="main" class="wrap">\n'
        + '      <div class="page-head">\n'
        + "        <h1>Changelog</h1>\n"
        + "        <p>Every FocusGuard release, newest first, with the files to install and verify it.</p>\n"
        + "      </div>\n\n"
        + '      <section class="section measure" aria-label="Releases">\n'
        + f'        <p class="note">Every release is signed with the same certificate (SHA-256 <code class="fingerprint">{fingerprint.group(1)}</code>). <a href="start.html#verify">How to verify a download</a>.</p>\n'
        + "\n".join(articles)
        + "\n      </section>\n"
        + template[foot_start:]
    )
    open(os.path.join(ROOT, "docs", "changelog.html"), "w", encoding="utf-8").write(page)
    print(f"Wrote docs/changelog.html with {len(articles)} releases")


if __name__ == "__main__":
    main()
