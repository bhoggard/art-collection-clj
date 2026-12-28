(ns collection.report
  "A summary of the public data, for checking a fresh export."
  (:require [clojure.string :as str]
            [collection.ingest :as ingest]))

(defn- decade [{:keys [year]}]
  (when year (* 10 (quot year 10))))

(defn summary [{:keys [works artists]}]
  {:works (count works)
   :artists (count artists)
   :images (count (mapcat :images works))
   :categories (frequencies (map :category works))
   :decades (frequencies (map decade works))
   :no-image (filterv (comp empty? :images) works)
   :no-year (filterv (comp nil? :year) works)
   :no-category (filterv (comp nil? :category) works)})

(defn- counts [title rows]
  (into [(str "\n" title)]
        (for [[label n] rows] (format "  %-24s %4d" label n))))

(defn- listing [title works]
  (into [(str "\n" title ": " (count works))]
        (for [{:keys [id title]} works] (str "  " id "  " title))))

(defn text [collection]
  (let [{:keys [works artists images categories decades no-image no-year no-category]}
        (summary collection)]
    (str/join
     "\n"
     (concat
      [(str works " public works, " artists " artists, " images " images")]
      (counts "Categories" (for [[category n] (sort-by (comp - val) categories)]
                        [(or category "(none)") n]))
      (counts "Decades" (for [[decade n] (sort-by #(or (key %) 9999) decades)]
                          [(if decade (str decade "s") "(undated)") n]))
      (listing "No image" no-image)
      (listing "No category" no-category)
      (listing "No date" no-year)))))

(defn run []
  (println (text (ingest/load-collection))))
