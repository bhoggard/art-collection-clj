# Art Collection

Art collection static website using Clojure based on [Artwork Archive](https://www.artworkarchive.com/) data

## Development

[mise](https://mise.jdx.dev/) installs Babashka:

    mise trust && mise install

Export the pieces and contacts from Artwork Archive as `PiecesExport.csv` and
`ContactsExport.csv`, and put both in `~/art-collection-data` or a folder named
by `ART_DATA_DIR`. They contain private data, so keep them out of this repo.

    bb test      run the tests
    bb report    summarise the public works in the export

See [docs/PLAN.md](docs/PLAN.md) for the plan.
