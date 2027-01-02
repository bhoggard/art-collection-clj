# Plan: Hoggard Wagner Art Collection, static site in Clojure

## Goal

A public site for the collection: a fresh random selection on each home page
load, a page per artwork, a page per artist, and search with filters. Private
data (prices, locations, contact details) never reaches the output.

Artwork Archive stays the system of record. Data flows one way:

    CSV export -> parse -> public data only -> HTML + images -> Cloudflare

This replaces the Astro/Neon version (`astro-art-collection`). Its requirements
carry over from `.planning/PROJECT.md`, except where noted below.

## What the data looks like

From the export of 28 December 2026. Its public count matches the live Artwork
Archive profile:

| | |
|---|---|
| Artworks in the export | 906 |
| Marked public | 367 |
| Artists with public works | 251 (190 have one work) |
| Images of public works | 375: 354 JPEG, 15 TIFF, 5 PNG, 1 GIF, about 414 MB |
| Longest side of images | half are 600 px or less; 57 are 1920 px or more |
| Public works with no image | 17 |
| Public works with no date | 75 |
| Public works with no category | 6 |
| Category values | 10, already clean, counting Collage |
| Distinct medium values | about 265, free text |
| Artists with a bio / nationality / birth date / website | 0 / 8 / 7 / 22 |

What follows from that:

- **No database.** The whole export parses on every build.
- **No search engine.** Searchable text for all public works is about 68 KB, so
  plain JavaScript on one page can handle search and filters.
- **Filter by category, not medium.** Show medium as text only. The export
  called this column `Type` until late 2026. Collage is a subcategory of Mixed
  Media there, but the site shows it as its own category.
- **Artist pages will be short.** There are no bios, so they are mostly a name
  and one or two works. Design for that.
- **Descriptions contain two kinds of markup.** About 40 public descriptions have
  Textile links such as `"text":<http://...>` or HTML `<a>` tags. Both must be
  turned into safe links.

## Decisions

| Area | Choice | Why |
|---|---|---|
| Runtime | Babashka | Starts instantly, has a REPL, and bundles CSV, Hiccup, HTTP and test libraries. Keep the code portable so it can move to JVM Clojure if needed. |
| HTML | Hiccup 2 | Pages are plain functions, and strings are escaped by default. |
| CSS | One hand-written stylesheet | A few page types don't justify Tailwind and Node. |
| Images | Resized locally with libvips, deployed with the site | About 1,100 files. No R2 bucket or upload tracking. |
| Hosting | Cloudflare Workers static assets, no Worker script | Cloudflare's recommended route for new static sites. The free plan allows 20,000 files. |
| Deploys | From the Mac with `bb deploy` | The CSVs stay on this machine, never in GitHub or CI. |
| Source data | `~/art-collection-data`, set by `ART_DATA_DIR` | Outside the repo, so it can't be committed by accident. |

### Changes from the July requirements

- Server rendering is dropped. The home page picks its random works in the
  browser, with a fixed selection in the HTML for visitors without JavaScript.
- R2 is dropped in favour of deploying images with the site.
- Category and decade filters move from v2 into v1.
- Seller name is left out. The provenance notes usually cover it already.

## Privacy rules

1. **Allowlist, not blocklist.** The parser copies only the columns named below.
   A new column in the export is ignored until someone adds it.
2. **Filter first.** Rows without `Public = true` are dropped before anything
   else sees them, and their images are never downloaded.
3. **Contacts are looked up only for artists of public works.**
4. **Every build is checked** (see phase 2), and a failed check blocks deploys.

Pieces: `Piece Id`, `Name`, `Artist Id(s)`, `Category`, `Subcategory`, `Medium`, `Height`, `Width`,
`Depth`, `Dimension Field Override`, `Creation Date`, `Description`, `Signed`,
`Provenance Notes`, `Purchase Date` (year only), `Edition Info`, image URLs and captions, `Public`.

Contacts: `Contact Id`, `First Name`, `Last Name`, `Birth Date`, `Death Date`,
`Nationality`, `Website`, `Instagram URL`, `Bio`. Only the year is kept from birth and death
dates.

`Notes` is deliberately excluded: 8 public works mention prices there.

## Data shape

```clojure
{:id 123456
 :title "Untitled"
 :artist-ids [98765]         ; always at least one
 :category "Photography"
 :medium "c-print"
 :dimensions "20 x 24 in"
 :year 2004                  ; nil when undated
 :description "..."          ; Textile source
 :provenance "..."
 :edition "3/10"
 :signed? true
 :images [{:url "https://..." :caption nil}]}
```

Read columns by header name, not position. The build stops with a clear message
if an expected column is missing. Rows with attached files are longer than the
header, but the extra cells are at the end and can be ignored.

## URLs

| Page | URL |
|---|---|
| Home | `/` |
| All works, search and filters | `/works/?q=&category=&decade=` |
| Artwork | `/works/{piece-id}/` |
| All artists | `/artists/` |
| Artist | `/artists/{name-slug}/` |
| Exhibition | `/exhibitions/{file name}/` |
| About | `/about/` |

Artworks use the Artwork Archive ID because 60 public works share a title with
another one, and an ID survives a title change. Artist names are currently
unique. The build fails if two ever produce the same slug.

## Layout

    mise.toml               pins Babashka
    bb.edn                  tasks: build, serve, test, check, images, deploy
    wrangler.jsonc          points at public/
    src/collection/
      ingest.clj            CSV -> public maps
      report.clj            summary of an export
      textile.clj           links and italics -> Hiccup
      images.clj            download, cache, resize
      pages.clj             Hiccup page functions
      build.clj             writes public/
      check.clj             privacy and link checks on public/
    content/                about.md, exhibitions/ and artists.edn
    resources/              site.css, scripts, fonts, favicon, sort-names.edn
    test/                   clojure.test, invented fixture data only
    cache/                  downloaded and resized images, git-ignored
    public/                 build output, git-ignored

## Phases

Each phase ends with something that works. Write tests before code for
ingest, Textile and the checks.

### 1. Read the export

- [x] `bb.edn`, namespaces and the test runner. Add `public/`,
      `.clj-kondo/.cache/`, `.lsp/`, `.wrangler/` and `*.csv` to `.gitignore`.
- [x] Parse both files by header name, using the allowlist above.
- [x] Port the rules worth keeping from the old importer: strip zero-width
      spaces, collapse whitespace, take the year from `YYYY` or `YYYY-MM`.
- [x] Print a report: counts, plus works missing an image, date or category.

**Done when** the December export gives 367 works and 251 artists, with none
unresolved, and a missing column stops the build.

### 2. Two real pages, online

- [x] Artwork page and artist page, unstyled apart from basic layout.
- [x] Textile links and italics, and HTML `<a>` tags, converted. Only `http` and `https` links allowed.
- [x] `bb check` fails if `public/` contains any email, phone number or street
      address from the contacts file, a page for a non-public work, or a broken
      internal link.
- [x] `bb deploy` runs test, build and check, then `wrangler deploy` to a
      `workers.dev` address marked `noindex`.
- [x] First deploy, to https://hoggard-wagner-collection.bhoggard.workers.dev/

Pages have no images yet: the export links to full-size originals, which must
not be published.

**Done when** every public work and artist has a page at a temporary address.
This proves the whole pipeline before any design work.

### 3. Images

- [x] Download originals of public images into `cache/original/`, skipping
      those already there. This also gives you a local copy independent of
      Artwork Archive.
- [x] Resize to about 480, 960 and 1920 px (longest side) WebP without enlarging, and
      convert the other formats. Most images are too small for the larger sizes.
      Fail on a bad download rather than publishing a gap.
- [x] Use `srcset`, and set width and height so pages don't jump.
- [x] Name files by the image ID inside the token in each link, since the rest
      of the link may change between exports.
- [x] Remove metadata. 121 originals have camera details; none has a location
      today, but a future one could.
- [x] Handle two CMYK images and images with transparency.

**Done when** a second run downloads nothing and no page links to
`artworkarchive.com`.

### 4. Browse and search

- [x] `/works/` lists all works in the HTML, so it works without JavaScript.
- [x] `works.js` filters by text (title, artist, medium), category and decade, with
      counts and an "undated" option.
- [x] Filters live in the query string, so views can be shared and Back works.
- [x] Ignore accents and case when matching.
- [x] Home page picks random works on each load.
- [x] `/artists/` lists artists alphabetically by last name, corrected
      by `resources/sort-names.edn` where Artwork Archive has it wrong.

**Done when** you can filter to 1990s photography, open a work, press Back and
find the filters still set.

### 5. Design

- [x] White page, whole images on a wide grid of 4, 3 or 2 columns, and the blue
      of the first hoggardwagner.org (`#0829db`) for the site title.
- [x] Never enlarge an image past its own size.
- [x] Artwork pages follow the order of a gallery wall label.
- [x] Libre Franklin, served from the site, since titles need a true italic.
- [x] Check phones, keyboard use, contrast, very long titles, very wide and very
      tall images, and works with no image.
- [ ] Barry's review.

### 6. Launch

- [ ] Fresh export from Artwork Archive. Compare its public count with
      the live profile.
- [x] Social sharing images: a work's own image, or `resources/share.png`.
      Previews work once the final address does.
- [x] About page with copyright notice, from `content/about.md`.
- [x] Contact email on the About page: admin@hoggardwagner.org.
- [x] Check that mail to that address arrives.
- [x] Exhibition pages, from `content/exhibitions/`, linked from their works.
- [x] Artist dates and websites from the old site, in `content/artists.edn`, plus
      Instagram links and exhibitions on artist pages.
- [x] Sitemap and `robots.txt`.
- [x] Redirects from the current site, from `content/old-site.edn`.
- [x] `noindex` only on the `workers.dev` address.
- [ ] Connect the domain. `wrangler.jsonc` attaches `www` on the next deploy; a
      redirect rule in Cloudflare sends the bare hoggardwagner.org to it. Leave
      the MX records for its email alone, and `admin.hoggardwagner.org`.
      To undo: remove the custom domain from the Worker, and add a proxied A
      record for `www` to 207.244.121.250 (Opalstack).

**Updating afterwards:** export both CSVs, replace the files, run `bb deploy`.

## Settled questions

Decided 2026-12-28:

1. **This replaces hoggardwagner.org**, without its Installation Views, contact
   form or Twitter links. The About page has press links, the mailing list and
   an email link.
2. **Old artwork links** (`/Detail/objects/{id}`) redirect to the same work,
   matched by title, artist and image. Works no longer shown go to their
   artist, or to `/works/`.
3. **All provenance is published**, including notes naming private people. It is
   already public on hoggardwagner.org and Artwork Archive (confirmed
   2026-12-29).

## Not in v1

Bios, tags and collections (almost no public data for them), filtering by
seller or year acquired, an editing interface, and Artwork Archive's attached
files, which stay private.
