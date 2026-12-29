# Art Collection

Art collection static website using Clojure based on [Artwork Archive](https://www.artworkarchive.com/) data

## Development

[mise](https://mise.jdx.dev/) installs Babashka, and Wrangler for deploying to Cloudflare.
[libvips](https://www.libvips.org/) resizes the images:

    mise trust && mise install
    brew install vips

Export the pieces and contacts from Artwork Archive as `PiecesExport.csv` and
`ContactsExport.csv`, and put both in `~/art-collection-data` or a folder named
by `ART_DATA_DIR`. They contain private data, so keep them out of this repo.

    bb test      run the tests
    bb report    summarise the public works in the export
    bb images    download new images and make resized copies
    bb build     write the site to public/
    bb check     check public/ for private data and broken links
    bb serve     build, then serve the site locally
    bb deploy    test, update images, build, check, then publish to Cloudflare

Images are kept in `cache/`, which git ignores, so each one is downloaded only
once. To change the sizes or quality, edit `src/collection/images.clj`, delete
`cache/web` and run `bb images`.

Run `wrangler login` once before the first deploy.

## Editing the About page

The page is `content/about.md`, written in Markdown. It must start with a
`# Heading`, and can't contain HTML. After editing it, run `bb build` to preview
the change or `bb deploy` to publish it.

See [docs/PLAN.md](docs/PLAN.md) for the plan.
