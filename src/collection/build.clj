(ns collection.build
  "Writes the site to a folder, replacing whatever was there."
  (:require [babashka.fs :as fs]
            [collection.ingest :as ingest]
            [collection.pages :as pages]))

(def headers
  ;; Remove X-Robots-Tag at launch, so search engines can list the site.
  "/*\n  X-Robots-Tag: noindex\n  X-Content-Type-Options: nosniff\n")

(defn run [dir]
  (let [collection (ingest/load-collection)
        files (assoc (pages/site collection)
                     "site.css" (slurp "resources/site.css")
                     "_headers" headers)]
    (fs/delete-tree dir)
    (doseq [[path text] files
            :let [file (fs/file dir path)]]
      (fs/create-dirs (fs/parent file))
      (spit file text))
    (println "Wrote" (count files) "files to" dir)))
