(ns collection.check
  "Checks the built site before it can be deployed. It reads the export itself
  instead of trusting the parser, so a mistake there still gets caught."
  (:require [babashka.fs :as fs]
            [clojure.string :as str]
            [collection.images :as images]
            [collection.ingest :as ingest]
            [collection.pages :as pages]))

(def required-private ["Email" "Phone" "Address1"])

(def optional-private
  ["Secondary Email" "Work Phone" "Mobile Phone" "Address2"
   "Secondary Address1" "Secondary Address2"])

(defn- records [[header & rows]]
  (let [header (map #(str/replace-first % "\uFEFF" "") header)]
    (map #(zipmap header %) rows)))

(defn- unescape [s]
  (reduce (fn [s [entity character]] (str/replace s entity character))
          s
          [["&lt;" "<"] ["&gt;" ">"] ["&quot;" "\""] ["&apos;" "'"]
           ["&#39;" "'"] ["&amp;" "&"]]))

(defn- phone-key
  "The last ten digits, so different ways of writing a number compare equal."
  [s]
  (let [digits (str/replace (or s "") #"\D" "")]
    (when (<= 10 (count digits))
      (subs digits (- (count digits) 10)))))

(defn- private-details
  "Phone numbers by key, and other private values by lower-case text. Each maps
  to a description that doesn't repeat the value."
  [contacts]
  (let [columns (concat required-private optional-private)
        entries (for [contact contacts
                      column columns
                      :let [value (ingest/clean (contact column))]
                      :when value]
                  [column value (str column " of contact " (contact "Contact Id"))])]
    {:phones (into {} (for [[column value label] entries
                            :when (str/includes? column "Phone")
                            :let [k (phone-key value)]
                            :when k]
                        [k label]))
     :texts (into {} (for [[column value label] entries
                           ;; Very short values, such as "2F", match by chance.
                           :when (and (not (str/includes? column "Phone"))
                                      (< 5 (count value)))]
                       [(str/lower-case value) label]))}))

(defn- private-problems [{:keys [phones texts]} text]
  (let [lower (str/lower-case text)]
    (concat
     (for [[value label] texts :when (str/includes? lower value)] label)
     (for [candidate (re-seq #"\+?\d[\d\s().-]{8,}\d" text)
           :let [label (some-> (phone-key candidate) phones)]
           :when label]
       label))))

(defn- missing-file?
  "True when an address on this site, starting with /, leads nowhere."
  [files url]
  (let [path (str/replace url #"[?#].*" "")]
    (not (contains? files (cond-> (subs path 1)
                            (str/ends-with? path "/") (str "index.html"))))))

(defn- redirect-problems [files]
  (for [line (str/split-lines (get files "_redirects" ""))
        :let [[_ target] (str/split line #" ")]
        :when (and target
                   (not (str/includes? target ":splat"))
                   (missing-file? files target))]
    (str "_redirects: broken link " target)))

(defn- link-problems [files html]
  (for [url (concat
             (map second (re-seq #"<meta content=\"([^\"]*)\" property=\"og:(?:image|url)\"" html))
             (map second (re-seq #"(?:href|src)=\"([^\"]*)\"" html))
             (for [[_ srcset] (re-seq #"srcset=\"([^\"]*)\"" html)
                   candidate (str/split srcset #",\s*")]
               (first (str/split candidate #"\s+"))))
        ;; Full addresses on the final site must exist here too.
        :let [url (if (str/starts-with? url (str pages/site-url "/"))
                    (subs url (count pages/site-url))
                    url)]
        :let [problem (cond
                        (re-find #"^(?:https?://|mailto:)" url) nil
                        (not (str/starts-with? url "/")) (str "unsafe link " url)
                        (missing-file? files url) (str "broken link " (str/replace url #"[?#].*" "")))]
        :when problem]
    problem))

(defn- image-file-problems
  "Image files that don't belong to a public work."
  [files public-pieces]
  (let [image-id #(try (images/image-id %) (catch Exception _ nil))
        public-ids (into #{} (for [piece public-pieces
                                   [url-column] ingest/image-columns
                                   :let [url (ingest/clean (piece url-column))
                                         id (some-> url image-id)]
                                   :when id]
                               (str id)))]
    (for [path (sort (keys files))
          :when (str/starts-with? path "images/")
          :let [[_ id] (re-matches #"images/(\d+)-\d+\.webp" path)]
          :when (not (public-ids id))]
      (str path " isn't an image of a public work"))))

(defn problems
  "Descriptions of everything wrong with the site. `files` maps paths to text."
  [files piece-rows contact-rows]
  (when-let [missing (seq (remove (set (first contact-rows)) required-private))]
    (throw (ex-info (str "Can't check for private details. " ingest/contacts-file
                         " is missing columns: " (str/join ", " missing))
                    {:missing missing})))
  (let [pieces (records piece-rows)
        public? #(= "true" (some-> (% "Public") ingest/clean str/lower-case))
        public-ids (into #{} (comp (filter public?) (map #(% "Piece Id"))) pieces)
        page-ids (into #{} (keep #(second (re-matches #"works/([^/]+)/index\.html" %)))
                       (keys files))
        private-images (for [piece (remove public? pieces)
                             [url-column] ingest/image-columns
                             :let [url (ingest/clean (piece url-column))]
                             :when url]
                         [url (str "image of work " (piece "Piece Id"))])
        details (private-details (records contact-rows))]
    (vec
     (distinct
      (concat
       (when (empty? public-ids) ["the export has no public works"])
       (for [id (sort (remove public-ids page-ids))] (str "work " id " isn't public"))
       (for [id (sort (remove page-ids public-ids))] (str "work " id " has no page"))
       (image-file-problems files (filter public? pieces))
       (redirect-problems files)
       (for [[path html] (sort files)
             :when (str/ends-with? path ".html")
             :let [text (unescape html)]
             problem (concat
                      (map #(str "private: " %) (private-problems details text))
                      (for [[url label] private-images :when (str/includes? text url)]
                        (str "private: " label))
                      (when (re-find #"artworkarchive\.com/images?/" text)
                        ["private: link to an original image"])
                      (link-problems files html)
                      (when (re-find #"&lt;(?:a\s|/a|https?:)|&quot;:(?:&lt;)?https?:" html)
                        ["unconverted markup"]))]
         (str path ": " problem)))))))

(defn- read-site [dir]
  (into {} (for [file (fs/glob dir "**" {:hidden true})
                 :when (fs/regular-file? file)
                 :let [path (str/join "/" (fs/components (fs/relativize dir file)))]]
             [path (if (or (str/ends-with? path ".html") (= "_redirects" path)) (slurp (fs/file file)) "")])))

(defn- metadata-problems [dir]
  (for [file (fs/glob dir "images/*.webp")
        :when (images/metadata? (fs/read-all-bytes file))]
    (str "images/" (fs/file-name file) " contains metadata")))

(defn run [dir]
  (let [files (read-site dir)
        found (concat
               (problems files
                         (ingest/read-rows (ingest/data-dir) ingest/pieces-file)
                         (ingest/read-rows (ingest/data-dir) ingest/contacts-file))
               (metadata-problems dir))]
    (if (seq found)
      (do (run! println found)
          (println (count found) "problems. Don't deploy this build.")
          (System/exit 1))
      (println "Checked" (count files) "files: no problems"))))
