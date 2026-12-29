(ns collection.build
  "Writes the site to a folder, replacing whatever was there."
  (:require [babashka.fs :as fs]
            [clojure.edn :as edn]
            [collection.exhibitions :as exhibitions]
            [collection.images :as images]
            [collection.ingest :as ingest]
            [collection.pages :as pages]))

(def headers
  ;; Remove X-Robots-Tag at launch, so search engines can list the site.
  (str "/*\n  X-Robots-Tag: noindex\n  X-Content-Type-Options: nosniff\n\n"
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
        files (assoc (pages/site collection
                                 {:about (slurp "content/about.md")
                                  :exhibitions (exhibitions/load-all)
                                  :sort-names (edn/read-string
                                               (slurp "resources/sort-names.edn"))})
                     "site.css" (slurp "resources/site.css")
                     "home.js" (slurp "resources/home.js")
                     "works.js" (slurp "resources/works.js")
                     "favicon.svg" (slurp "resources/favicon.svg")
                     "_headers" headers)]
    (fs/delete-tree dir)
    (doseq [[path text] files
            :let [file (fs/file dir path)]]
      (fs/create-dirs (fs/parent file))
      (spit file text))
    (fs/copy-tree "resources/fonts" (fs/path dir "fonts"))
    (fs/create-dirs (fs/path dir "images"))
    (doseq [file image-files]
      (fs/copy (fs/path images/web-dir file) (fs/path dir "images" file)))
    (println "Wrote" (count files) "pages and" (count image-files) "images to" dir)))
