# Art Collection

Art collection static website using Clojure based on [Artwork Archive](https://www.artworkarchive.com/) data

## Development

[mise](https://mise.jdx.dev/) installs Babashka, and Wrangler for deploying to Cloudflare:

    mise trust && mise install

Export the pieces and contacts from Artwork Archive as `PiecesExport.csv` and
`ContactsExport.csv`, and put both in `~/art-collection-data` or a folder named
by `ART_DATA_DIR`. They contain private data, so keep them out of this repo.

    bb test      run the tests
    bb report    summarise the public works in the export
    bb build     write the site to public/
    bb check     check public/ for private data and broken links
    bb serve     build, then serve the site locally
    bb deploy    test, build, check, then publish to Cloudflare

Run `wrangler login` once before the first deploy.

See [docs/PLAN.md](docs/PLAN.md) for the plan.
