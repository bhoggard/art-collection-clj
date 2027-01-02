(ns collection.build
  "Writes the site to a folder, replacing whatever was there."
  (:require [babashka.fs :as fs]
            [clojure.edn :as edn]
            [collection.exhibitions :as exhibitions]
            [collection.images :as images]
            [collection.ingest :as ingest]
            [collection.pages :as pages]
            [collection.redirects :as redirects]))

(def headers
  ;; Search engines should list the real address, not Cloudflare's copy of it.
  (str "https://hoggard-wagner-collection.bhoggard.workers.dev/*\n  X-Robots-Tag: noindex\n\n"
       "/*\n  X-Content-Type-Options: nosniff\n\n"
       "/images/*\n  Cache-Control: public, max-age=604800\n\n"
       "/fonts/*\n  Cache-Control: public, max-age=31536000, immutable\n"))

(defn run [dir]
  (let [collection (-> (ingest/load-collection)
                       (ingest/add-artist-details (edn/read-string (slurp "content/artists.edn")))
                       (images/attach (images/load-index)))
        image-files (for [work (:works collection)
                          image (:images work)
                          size (:sizes image)]
                      (:file size))
        exhibitions (exhibitions/load-all)
        pages (pages/site collection
                          {:about (slurp "content/about.md")
                           :exhibitions exhibitions
                           :sort-names (edn/read-string (slurp "resources/sort-names.edn"))})
        files (assoc pages
                     "site.css" (slurp "resources/site.css")
                     "home.js" (slurp "resources/home.js")
                     "works.js" (slurp "resources/works.js")
                     "favicon.svg" (slurp "resources/favicon.svg")
                     "sitemap.xml" (pages/sitemap pages)
                     "robots.txt" (str "User-agent: *\nAllow: /\n\nSitemap: " pages/site-url "/sitemap.xml\n")
                     "_redirects" (redirects/text collection exhibitions
                                                  (edn/read-string (slurp "content/old-site.edn")))
                     "_headers" headers)]
    (fs/delete-tree dir)
    (doseq [[path text] files
            :let [file (fs/file dir path)]]
      (fs/create-dirs (fs/parent file))
      (spit file text))
    (fs/copy "resources/share.png" (fs/path dir "share.png"))
    (fs/copy-tree "resources/fonts" (fs/path dir "fonts"))
    (fs/create-dirs (fs/path dir "images"))
    (doseq [file image-files]
      (fs/copy (fs/path images/web-dir file) (fs/path dir "images" file)))
    (println "Wrote" (count files) "pages and" (count image-files) "images to" dir)))
