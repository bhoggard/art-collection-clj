(ns collection.ingest
  "Turns the Artwork Archive CSV export into public data.

  This is the privacy boundary. Only the columns listed here are ever read, only
  rows marked public are kept, and only artists of those works are looked up."
  (:require [babashka.fs :as fs]
            [clojure.data.csv :as csv]
            [clojure.java.io :as io]
            [clojure.string :as str]))

(def pieces-file "PiecesExport.csv")
(def contacts-file "ContactsExport.csv")

(def piece-columns
  ["Piece Id" "Name" "Artist Id(s)" "Category" "Subcategory" "Medium"
   "Height" "Width" "Depth"
   "Dimension Field Override" "Creation Date" "Description" "Signed"
   "Provenance Notes" "Purchase Date" "Edition Info" "Primary Image Url" "Primary Image Caption"
   "Public"])

(def image-columns
  "Pairs of URL and caption columns, in display order."
  (into [["Primary Image Url" "Primary Image Caption"]]
        (for [n (range 1 31)]
          [(str "Additional Image " n " URL")
           (str "Additional Image " n " Caption")])))

(def promoted-subcategories
  "Subcategories shown as categories of their own. Artwork Archive files collage
  under Mixed Media."
  #{"Collage"})

(def contact-columns
  ["Contact Id" "First Name" "Last Name" "Birth Date" "Death Date"
   "Nationality" "Website" "Instagram URL" "Bio"])

;; Values

(defn clean
  "Collapses whitespace and strips zero-width spaces. Blank becomes nil."
  [s]
  (some-> s
          (str/replace "\u200b" "")
          (str/replace #"\s+" " ")
          str/trim
          not-empty))

(defn- yes? [s]
  (= "true" (some-> (clean s) str/lower-case)))

(defn parse-year
  "Year from YYYY, YYYY-MM or YYYY-MM-DD, otherwise nil."
  [s]
  (some->> (clean s)
           (re-matches #"(\d{4})(?:-\d{2}){0,2}")
           second
           parse-long))

(defn- parse-id [column s]
  (or (some-> (clean s) parse-long)
      (throw (ex-info (str "Invalid " column ": " (pr-str s)) {:column column}))))

(defn- parse-ids [column s]
  (->> (str/split (or s "") #",")
       (keep clean)
       (mapv #(parse-id column %))))

(defn- category [row]
  (or (promoted-subcategories (clean (row "Subcategory")))
      (clean (row "Category"))))

(defn- dimensions [row]
  (or (clean (row "Dimension Field Override"))
      (let [sizes (->> ["Height" "Width" "Depth"]
                       (keep (comp clean row))
                       (map #(str/replace % #"\.0+$" "")))]
        (when (< 1 (count sizes))
          (str (str/join " x " sizes) " inches")))))

(defn- web-url [s]
  (let [url (clean s)]
    (when (and url (re-find #"(?i)^https?://" url))
      url)))

(defn decade
  "The first year of the work's decade, or nil when it has no date."
  [{:keys [year]}]
  (when year (* 10 (quot year 10))))

;; Rows

(defn- strip-bom [s]
  (str/replace-first s "\uFEFF" ""))

(defn- row-reader
  "Checks the header, then returns a function from a CSV row to a lookup by
  column name. Rows may be longer than the header, because Artwork Archive
  appends extra cells at the end."
  [file header required optional]
  (let [header (mapv #(str/trim (strip-bom %)) header)
        index (zipmap header (range))
        missing (remove index required)
        repeated (for [[column n] (frequencies header)
                       :when (and (< 1 n) (some #{column} required))]
                   column)]
    (when (seq missing)
      (throw (ex-info (str file " is missing columns: " (str/join ", " missing))
                      {:file file :missing missing})))
    (when (seq repeated)
      (throw (ex-info (str file " repeats columns: " (str/join ", " repeated))
                      {:file file :repeated repeated})))
    (let [index (select-keys index (concat required optional))]
      (fn [row]
        (fn [column]
          (some->> (index column) (get row)))))))

(defn- images [row]
  (vec (for [[url-column caption-column] image-columns
             :let [url (web-url (row url-column))]
             :when url]
         {:url url :caption (clean (row caption-column))})))

(defn- ->work [row]
  {:id (parse-id "Piece Id" (row "Piece Id"))
   :title (clean (row "Name"))
   :artist-ids (parse-ids "Artist Id(s)" (row "Artist Id(s)"))
   :category (category row)
   :medium (clean (row "Medium"))
   :dimensions (dimensions row)
   :year (parse-year (row "Creation Date"))
   :description (clean (row "Description"))
   :provenance (clean (row "Provenance Notes"))
   ;; Only the year is known for most works, which are dated 1 June.
   :acquired (parse-year (row "Purchase Date"))
   :edition (clean (row "Edition Info"))
   :signed? (yes? (row "Signed"))
   :images (images row)})

(defn- ->artist [row]
  (let [first-name (clean (row "First Name"))
        last-name (clean (row "Last Name"))]
    {:id (parse-id "Contact Id" (row "Contact Id"))
     :first-name first-name
     :last-name last-name
     :name (not-empty (str/join " " (remove nil? [first-name last-name])))
     :birth-year (parse-year (row "Birth Date"))
     :death-year (parse-year (row "Death Date"))
     :nationality (clean (row "Nationality"))
     :website (web-url (row "Website"))
     :instagram (web-url (row "Instagram URL"))
     :bio (clean (row "Bio"))}))

;; Collection

(defn- check-ids [works artist-ids]
  (doseq [[id n] (frequencies (map :id works))
          :when (< 1 n)]
    (throw (ex-info (str "Piece Id " id " appears more than once") {:id id})))
  (doseq [{:keys [id] ids :artist-ids} works]
    (when (empty? ids)
      (throw (ex-info (str "work " id " has no artist") {:id id})))
    (doseq [artist-id ids
            :when (not (artist-ids artist-id))]
      (throw (ex-info (str "artist " artist-id " of work " id
                           " is not in " contacts-file)
                      {:id id :artist-id artist-id})))))

(defn collection
  "Public works and their artists, from the parsed rows of both files."
  [[piece-header & piece-rows] [contact-header & contact-rows]]
  (let [piece (row-reader pieces-file piece-header piece-columns
                          (mapcat identity image-columns))
        contact (row-reader contacts-file contact-header contact-columns nil)
        works (into [] (comp (map piece)
                             (filter #(yes? (% "Public")))
                             (map ->work))
                    piece-rows)
        wanted (into #{} (mapcat :artist-ids) works)
        artists (into [] (comp (map contact)
                               (filter #(wanted (some-> (% "Contact Id") clean parse-long)))
                               (map ->artist))
                      contact-rows)]
    (check-ids works (into #{} (map :id) artists))
    {:works works :artists artists}))

(def ^:private artist-detail-checks
  {:birth-year int? :death-year int? :nationality string?
   :website web-url :instagram web-url})

(defn add-artist-details
  "Fills gaps in the export from content/artists.edn, a map from artists' full
  names to details. The export's own values win."
  [collection details]
  (doseq [[artist fields] details
          [field value] fields
          :let [valid? (artist-detail-checks field)]]
    (when-not (and valid? (valid? value))
      (throw (ex-info (str "content/artists.edn: " artist " has a problem with "
                           field " " (pr-str value))
                      {:artist artist :field field}))))
  (doseq [unknown (remove (into #{} (map :name) (:artists collection)) (keys details))]
    (println "content/artists.edn: no artist on the site is named" unknown))
  (update collection :artists
          (partial mapv (fn [artist]
                          (merge-with #(if (nil? %1) %2 %1)
                                      artist
                                      (details (:name artist)))))))

(defn data-dir []
  (or (not-empty (System/getenv "ART_DATA_DIR"))
      (str (fs/path (fs/home) "art-collection-data"))))

(defn read-rows [dir filename]
  (let [file (fs/file dir filename)]
    (when-not (fs/exists? file)
      (throw (ex-info (str "Can't find " file ". Set ART_DATA_DIR to the folder"
                           " holding the Artwork Archive export.")
                      {:file (str file)})))
    (with-open [reader (io/reader file)]
      (doall (csv/read-csv reader)))))

(defn load-collection
  ([] (load-collection (data-dir)))
  ([dir] (collection (read-rows dir pieces-file)
                     (read-rows dir contacts-file))))
