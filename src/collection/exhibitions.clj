(ns collection.exhibitions
  "Exhibitions of works from the collection, one Markdown file for each in
  content/exhibitions. The lines at the top of a file, between --- marks, give
  its title, year, details and works."
  (:require [babashka.fs :as fs]
            [clojure.string :as str]))

(def dir "content/exhibitions")

(defn parse
  "An exhibition from its file's name, without .md, and its text."
  [slug file-text]
  (let [fail (fn [problem] (throw (ex-info (str dir "/" slug ".md " problem) {:slug slug})))
        [_ header text] (or (re-matches #"(?s)\s*---\n(.*?)\n---[ \t]*(?:\n(.*))?" file-text)
                            (fail "must start with a title, year and works between --- lines"))
        lines (str/split-lines header)
        fields (into {}
                     (for [line lines
                           :let [[_ field value] (re-matches #"(\w+):[ \t]*(.*?)\s*" line)]
                           :when field]
                       [field (not-empty value)]))
        work-ids (vec (for [line lines
                            :when (str/starts-with? line "-")]
                        ;; The artist and title after the ID are for people.
                        (or (some-> (re-find #"^-\s*(\d+)\b" line) second parse-long)
                            (fail (str "has a work without an ID: " line)))))]
    (when (empty? work-ids) (fail "lists no works"))
    {:slug slug
     :title (or (fields "title") (fail "has no title"))
     :year (or (some-> (fields "year") parse-long) (fail "needs a year, such as 2012"))
     :details (fields "details")
     :work-ids work-ids
     :text (str/trim (or text ""))}))

(defn load-all
  "Every exhibition, newest first."
  []
  (->> (fs/glob dir "*.md")
       (map #(parse (fs/strip-ext (fs/file-name %)) (slurp (fs/file %))))
       (sort-by (juxt (comp - :year) :title))))
