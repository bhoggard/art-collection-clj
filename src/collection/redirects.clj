(ns collection.redirects
  "Sends addresses on the old hoggardwagner.org to the matching new pages, using
  content/old-site.edn. Cloudflare reads the result from _redirects."
  (:require [clojure.string :as str]
            [collection.pages :as pages]))

(def ^:private single-pages
  [["/About/Index" "/about/"]
   ["/About/Press" "/about/#press"]
   ["/About/Copyright" "/about/#copyright"]
   ["/About/DMCA" "/about/#copyright"]
   ["/About/InstallationViews" "/about/#exhibitions"]
   ["/Contact/Form" "/about/#contact"]
   ["/Gallery/Index" "/works/"]
   ["/Collections/index" "/works/"]])

(def ^:private patterns
  [["/index.php/*" "/:splat"]
   ["/Detail/objects/*" "/works/"]
   ["/Detail/entities/*" "/artists/"]
   ["/Detail/occurrences/*" "/about/#exhibitions"]
   ["/Detail/*" "/works/"]
   ["/Browse/*" "/works/"]
   ["/Search/*" "/works/"]
   ["/MultiSearch/*" "/works/"]])

(defn text
  "The _redirects file. `old` is the content of content/old-site.edn."
  [{:keys [works artists]} exhibitions old]
  (let [work-by-id (into {} (map (juxt :id identity)) works)
        artist-by-name (into {} (map (juxt :name identity)) artists)
        pages (fn [prefix targets target-by-key url]
                (for [[number k] (sort targets)
                      :let [target (target-by-key k)]
                      :when target]
                  [(str prefix number) (url target)]))
        singles (concat single-pages
                        (for [{:keys [slug] :as exhibition} exhibitions]
                          [(str "/Detail/occurrences/" slug) (pages/exhibition-url exhibition)])
                        (pages "/Detail/objects/" (:works old) work-by-id pages/work-url)
                        (pages "/Detail/objects/" (:works-by old) artist-by-name pages/artist-url)
                        (pages "/Detail/entities/" (:artists old) artist-by-name pages/artist-url))]
    (when (< 2000 (count singles))
      (throw (ex-info (str "Cloudflare allows 2,000 single redirects, but there are "
                           (count singles))
                      {})))
    (str/join (for [[from to] (concat singles patterns)]
                (str from " " to " 301\n")))))
