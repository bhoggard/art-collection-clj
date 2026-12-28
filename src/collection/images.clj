(ns collection.images
  "Downloads the original images and makes smaller WebP copies for the site.

  Both are kept in cache/, which git ignores, so only new images take any work.
  Deleting cache/web remakes the copies without downloading again. Originals are never published: they are full
  size and can carry camera and location details."
  (:require [babashka.fs :as fs]
            [babashka.process :as process]
            [cheshire.core :as json]
            [clojure.edn :as edn]
            [clojure.string :as str]
            [collection.ingest :as ingest])
  (:import (java.util Base64)))

(def sizes
  "Longest sides to make, in pixels."
  [480 960 1920])

(defn image-id
  "The ID inside an Artwork Archive image link. The rest of the link may change
  from one export to the next."
  [url]
  (or (try
        (when-let [[_ token] (re-find #"[?&]token=([A-Za-z0-9+/_-]+?)(?:=|%3D)*--" url)]
          (let [json-text (String. (.decode (Base64/getUrlDecoder)
                                            (str/escape token {\+ "-" \/ "_"})))
                id (get-in (json/parse-string json-text) ["_rails" "data"])]
            (when (int? id) id)))
        (catch Exception _ nil))
      (throw (ex-info (str "Can't find the image ID in " url
                           ". Artwork Archive may have changed its links.")
                      {:url url}))))

(defn target-sizes
  "Longest sides to make for an image, without enlarging it."
  [longest]
  (let [largest (min longest (peek sizes))]
    (conj (filterv #(< % largest) sizes) largest)))

(defn metadata?
  "True when WebP bytes contain EXIF or XMP metadata."
  [^bytes bytes]
  (and (< 20 (alength bytes))
       (= "VP8X" (String. bytes 12 4))
       (pos? (bit-and 0x0C (aget bytes 20)))))

(defn attach
  "Replaces the link to each original with its resized copies."
  [collection index]
  (let [resize (fn [work {:keys [url caption]}]
                 {:caption caption
                  :sizes (or (index (image-id url))
                             (throw (ex-info (str "No resized image for work " (:id work)
                                                  ". Run bb images first.")
                                             {:id (:id work)})))})]
    (update collection :works
            (partial mapv (fn [work]
                            (update work :images (partial mapv #(resize work %))))))))

;; Files

(def ^:private original-dir "cache/original")
(def web-dir "cache/web")
(def ^:private index-file "cache/index.edn")

(defn load-index []
  (if (fs/exists? index-file)
    (edn/read-string (slurp index-file))
    {}))

(defn- run-command [description & command]
  (let [{:keys [exit out err]} (apply process/sh command)]
    (when-not (zero? exit)
      (throw (ex-info (str "Can't " description ": " (str/trim err)) {})))
    out))

(defn- each
  "Calls f on every item, several at a time, and returns the results. Reports
  every failure together instead of stopping at the first."
  [f items]
  (let [results (doall (pmap #(try {:ok (f %)}
                                   (catch Exception e {:error (ex-message e)}))
                             items))]
    (when-let [errors (seq (keep :error results))]
      (throw (ex-info (str (count errors) " images failed:\n" (str/join "\n" errors)) {})))
    (map :ok results)))

(def ^:private extensions
  {"image/jpeg" "jpg" "image/png" "png" "image/tiff" "tiff" "image/gif" "gif"
   "image/webp" "webp"})

(defn- download [{:keys [id url]}]
  (let [part (fs/path original-dir (str id ".part"))
        content-type (run-command (str "download image " id)
                                  "curl" "-sSfL" "--retry" "3" "--max-time" "300"
                                  "-o" (str part) "-w" "%{content_type}" url)
        extension (extensions (first (str/split content-type #";")))]
    (when-not extension
      (throw (ex-info (str "Image " id " is an unexpected type: " content-type) {})))
    (fs/move part (fs/path original-dir (str id "." extension))
             {:replace-existing true})))

(defn- files-by-id [dir]
  (into {} (for [file (fs/list-dir dir)
                 :let [[_ id] (re-matches #"(\d+)\.(?!part$)\w+" (fs/file-name file))]
                 :when id]
             [(parse-long id) (str file)])))

(defn- dimensions
  "Width and height of each image file."
  [files]
  (into {} (each (fn [file]
                   (let [out (run-command (str "read " file) "vipsheader" file)
                         [_ width height] (re-find #": (\d+)x(\d+) " out)]
                     [file [(parse-long width) (parse-long height)]]))
                 files)))

(defn- resize [[original size output]]
  (let [part (str (fs/path (fs/parent output) (str "part-" (fs/file-name output))))]
    (run-command (str "resize " original)
                 "vipsthumbnail" (str original "[fail-on=truncated]")
                 "--size" (str size "x" size ">")
                 "--output-profile" "srgb"
                 "--path" (str part "[Q=82,keep=none]"))
    (fs/move part output {:replace-existing true})))

(defn run
  "Brings the resized images up to date with the public works in the export."
  []
  (when-not (fs/which "vipsthumbnail")
    (throw (ex-info "libvips isn't installed. Try: brew install vips" {})))
  (run! fs/create-dirs [original-dir web-dir])
  (let [images (for [work (:works (ingest/load-collection))
                     {:keys [url]} (:images work)]
                 {:id (image-id url) :url url})
        missing (remove (comp (files-by-id original-dir) :id) images)
        _ (println (count images) "images," (count missing) "to download")
        _ (each download missing)
        ;; Images already in the index, with every copy present, need no work.
        done (into {} (filter (fn [[_ copies]]
                                (every? #(fs/exists? (fs/path web-dir (:file %))) copies)))
                   (select-keys (load-index) (map :id images)))
        originals (select-keys (files-by-id original-dir)
                               (remove done (map :id images)))
        original-dimensions (dimensions (vals originals))
        outputs (into {} (for [[id original] originals
                               :let [longest (apply max (original-dimensions original))]]
                           [id (for [size (target-sizes longest)]
                                 [original size
                                  (str (fs/path web-dir (str id "-" size ".webp")))])]))
        to-make (remove (comp fs/exists? last) (mapcat val outputs))
        _ (println (count to-make) "resized copies to make")
        _ (each resize to-make)
        output-dimensions (dimensions (map last (mapcat val outputs)))
        index (into (into (sorted-map) done)
                    (for [[id copies] outputs]
                      [id (vec (for [[_ _ output] copies
                                     :let [[width height] (output-dimensions output)]]
                                 {:file (fs/file-name output)
                                  :width width :height height}))]))]
    (spit index-file (pr-str index))
    (println "Images are up to date")))
