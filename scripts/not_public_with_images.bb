#!/usr/bin/env bb
;; Lists works that have images but aren't marked public in Artwork Archive.
;; Run from the repo root. The output names private works, so don't commit it.
;;
;; Usage: bb scripts/not_public_with_images.bb [output.csv]

(require '[clojure.data.csv :as csv]
         '[clojure.java.io :as io]
         '[clojure.string :as str]
         '[collection.ingest :as ingest])

(def columns ["Piece Id" "Artist First" "Artist Last" "Name" "Creation Date" "Category"])

(defn public? [piece]
  (= "true" (some-> (piece "Public") ingest/clean str/lower-case)))

(defn image-count [piece]
  (count (keep (comp ingest/clean piece first) ingest/image-columns)))

(defn sort-key [piece]
  (mapv #(str/lower-case (or (piece %) "")) ["Artist Last" "Artist First" "Name"]))

(let [[header & rows] (with-open [r (io/reader (io/file (ingest/data-dir) ingest/pieces-file))]
                        (doall (csv/read-csv r)))
      _ (when-let [missing (seq (remove (set header) (conj columns "Public" "Primary Image Url")))]
          (throw (ex-info (str "Missing columns: " (str/join ", " missing)) {})))
      pieces (->> rows
                  (map #(zipmap header %))
                  (remove public?)
                  (filter (comp pos? image-count))
                  (sort-by sort-key))
      table (for [piece pieces]
              (conj (mapv piece columns) (str (image-count piece))))]
  (doseq [row table]
    (println (str/join " | " row)))
  (println (count pieces) "works")
  (when-let [path (first *command-line-args*)]
    (with-open [w (io/writer path)]
      (csv/write-csv w (cons (conj columns "Images") table)))
    (println "Wrote" path)))
