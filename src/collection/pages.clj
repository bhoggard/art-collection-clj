(ns collection.pages
  "Every page of the site, as a map from file path to HTML."
  (:require [clojure.string :as str]
            [collection.ingest :as ingest]
            [collection.textile :as textile]
            [hiccup2.core :as h]
            [nextjournal.markdown :as markdown])
  (:import (java.text Normalizer Normalizer$Form)))

(def site-name "Hoggard Wagner Collection")

(def site-url
  "The site's final address, for search engines and shared links."
  "https://www.hoggardwagner.org")

(defn- plain
  "Lower case, without accents."
  [s]
  (-> (Normalizer/normalize s Normalizer$Form/NFD)
      (str/replace #"\p{M}+" "")
      str/lower-case))

(defn slug [s]
  (-> (plain s)
      (str/replace #"[^a-z0-9]+" "-")
      (str/replace #"^-|-$" "")))

(defn work-url [{:keys [id]}] (str "/works/" id "/"))
(defn exhibition-url [{:keys [slug]}] (str "/exhibitions/" slug "/"))
(defn artist-url [{:keys [name]}] (str "/artists/" (slug name) "/"))

(defn years [{:keys [birth-year death-year]}]
  (cond
    (and birth-year death-year) (str birth-year "–" death-year)
    birth-year (str "born " birth-year)
    death-year (str "died " death-year)))

(def ^:private fonts
  ["/fonts/libre-franklin-latin-wght-normal.woff2"
   "/fonts/libre-franklin-latin-wght-italic.woff2"])

(defn- nav-link [url text section]
  [:a (cond-> {:href url} (= text section) (assoc :aria-current "page")) text])

(defn- sharing-tags [title path description images]
  (let [url (str site-url path)
        ;; Large enough to look good, without sending the biggest file.
        file (some->> (:sizes (first images))
                      (sort-by #(max (:width %) (:height %)))
                      (partition-by #(< 1000 (max (:width %) (:height %))))
                      first
                      last
                      :file)
        property (fn [property content]
                   (when content [:meta {:property property :content content}]))]
    (list
     [:link {:rel "canonical" :href url}]
     (when description [:meta {:name "description" :content description}])
     (property "og:site_name" site-name)
     (property "og:title" title)
     (property "og:description" description)
     (property "og:type" "website")
     (property "og:url" url)
     (property "og:image" (str site-url (if file (str "/images/" file) "/share.png")))
     [:meta {:name "twitter:card" :content "summary_large_image"}])))

(defn- layout
  "A whole page. `title` is nil on the home page, where the site's name is the
  heading. `section` is the navigation link to mark as current. `path`,
  `description` and `images` are for search engines and links shared elsewhere."
  [{:keys [title section path description images]} & body]
  (str "<!DOCTYPE html>\n"
       (h/html {:mode :html}
         [:html {:lang "en"}
          [:head
           [:meta {:charset "utf-8"}]
           [:meta {:name "viewport" :content "width=device-width, initial-scale=1"}]
           [:title (if title (str title " | " site-name) site-name)]
           (when path (sharing-tags (or title site-name) path description images))
           [:link {:rel "icon" :href "/favicon.svg" :type "image/svg+xml"}]
           (for [font fonts]
             [:link {:rel "preload" :href font :as "font" :type "font/woff2"
                     :crossorigin "anonymous"}])
           [:link {:rel "stylesheet" :href "/site.css"}]]
          [:body
           [:header
            [(if title :p :h1) {:class "site-title"} [:a {:href "/"} site-name]]
            [:nav
             (nav-link "/works/" "Works" section)
             (nav-link "/artists/" "Artists" section)
             (nav-link "/about/" "About" section)]]
           (into [:main] body)]])))

(defn- artist-links [artists]
  (interpose ", " (for [artist artists]
                    [:a {:href (artist-url artist)} (:name artist)])))

(defn- decade-slug [work]
  (if-let [decade (ingest/decade work)] (str decade "s") "undated"))

(defn- search-text
  "What the search box looks through. Must match normalize in works.js."
  [{:keys [title medium]} artists]
  (-> (str/join " " (concat [title] (map :name artists) [medium]))
      plain
      (str/replace #"['’]" "")
      (str/replace #"[^\p{L}\p{N}]+" " ")
      str/trim))

(defn- pager
  "Links to the pages before and after this one. Each is a pair of URL and
  description, or nil at the ends of the list."
  [kind [previous following]]
  (let [link (fn [[url description] rel text]
               (if url
                 [:a {:href url :rel rel :aria-label (str text " " kind ": " description)
                      :title description}
                  text]
                 ;; Keeps the other link in the same place.
                 [:span {:aria-hidden "true"} text]))]
    [:nav {:class "pager" :aria-label (str "More " kind "s")}
     (link previous "prev" "Previous")
     (link following "next" "Next")]))

(defn- with-neighbours
  "Pairs each item with the items before and after it."
  [items]
  (map (fn [previous item following] [item [previous following]])
       (cons nil items)
       items
       (concat (rest items) [nil])))

(defn- size-style
  "Passes an image's size to the stylesheet, which uses it to avoid enlarging
  the image and to keep the page from jumping as it loads."
  [{:keys [width height]}]
  (str "--w:" width ";--h:" height))

(defn- srcset [sizes]
  (str/join ", " (map #(str "/images/" (:file %) " " (:width %) "w") sizes)))

(defn- thumbnail [{:keys [images]}]
  (if-let [sizes (:sizes (first images))]
    (let [{:keys [width height] :as largest} (peek sizes)
          small (or (seq (remove #(< 960 (max (:width %) (:height %))) sizes))
                    (take 1 sizes))]
      [:img {:src (str "/images/" (:file (first small)))
             :srcset (srcset small)
             :sizes (str "min(" width "px, (min-width: 64rem) 24vw, (min-width: 40rem) 32vw, 46vw)")
             :width width :height height :style (size-style largest)
             :alt "" :loading "lazy"}])
    [:span {:class "no-image"} "No image"]))

(defn- titled
  "A work's title in italics, with its year."
  [{:keys [title year]}]
  (list [:cite title] (when year (str ", " year))))

(defn- card
  "One work in a grid. Artists are left out on their own pages."
  ([work] (card work nil {}))
  ([work artists attributes]
   [:li attributes
    ;; The title links to the same page, so keyboards and screen readers can
    ;; skip this one.
    [:a {:href (work-url work) :class "picture" :tabindex "-1" :aria-hidden "true"}
     (thumbnail work)]
    [:div {:class "caption"}
     (when artists [:p (artist-links artists)])
     [:p [:a {:href (work-url work)} (titled work)]]]]))

(defn- grid [attributes cards]
  (into [:ul (update attributes :class #(str/join " " (remove nil? ["grid" %])))] cards))

(defn- image
  "One image, with sizes for the browser to choose from."
  [{:keys [sizes caption]} description first?]
  (let [{:keys [file width height] :as largest} (peek sizes)]
    [:figure
     [:img (cond-> {:src (str "/images/" file)
                    :srcset (srcset sizes)
                    :sizes (str "min(" width "px, (min-width: 56rem) 66vw, 92vw)")
                    :width width
                    :height height
                    :style (size-style largest)
                    :alt (or caption description)}
             (not first?) (assoc :loading "lazy"))]
     (when caption [:figcaption caption])]))

(defn- exhibition-list [exhibitions]
  (into [:ul]
        (for [{:keys [title year] :as exhibition} exhibitions]
          [:li [:a {:href (exhibition-url exhibition)} title] ", " year])))

(defn- work-page
  "The text follows the order of a gallery wall label."
  [{:keys [title medium dimensions year edition signed? category description
           provenance acquired images]
    :as work}
   artists
   exhibitions
   neighbours]
  (let [by (str title " by " (str/join ", " (map :name artists)))
        ;; Images without :sizes still point at the original, so never show those.
        images (filter :sizes images)
        lines (remove nil? [medium
                            dimensions
                            (when edition (str "Edition: " edition))
                            (when signed? "Signed")])
        related (remove nil?
                        [(when category
                           [(str "/works/?category=" (slug category)) category])
                         (when year
                           [(str "/works/?decade=" (decade-slug work))
                            (str "The " (decade-slug work))])])]
    (layout
     {:title by
      :path (work-url work)
      :description (str (str/join ", " (remove nil? [medium year]))
                        (when (or medium year) ". ")
                        site-name ".")
      :images images}
     (pager "work" neighbours)
     [:article {:class "work"}
      [:div {:class "images"}
       (if (seq images)
         (map #(image %1 by %2) images (cons true (repeat false)))
         [:p {:class "no-image"} "No image"])]
      [:div {:class "label"}
       [:p {:class "artist"} (artist-links artists)]
       [:h1 (titled work)]
       (when (seq lines) (into [:ul] (map (fn [line] [:li line])) lines))
       (when description
         [:div {:class "description"} (textile/->hiccup description)])
       (when (or provenance acquired)
         [:section
          [:h2 "Provenance"]
          (when provenance [:div (textile/->hiccup provenance)])
          (when acquired [:p (str "Acquired " acquired)])])
       (when (seq exhibitions)
         [:section
          [:h2 "Exhibitions"]
          (exhibition-list exhibitions)])
       (when (seq related)
         [:section
          [:h2 "See more"]
          (into [:ul] (map (fn [[url text]] [:li [:a {:href url} text]])) related)])]])))

(defn- artist-page [{:keys [name nationality website instagram bio] :as artist}
                    works exhibitions neighbours]
  (layout
   {:title name
    :path (artist-url artist)
    :description (str (count works) (if (= 1 (count works)) " work" " works") " by " name
                      " in the " site-name ".")
    :images (some #(when (:sizes (first (:images %))) (:images %)) works)}
   (pager "artist" neighbours)
   [:h1 name]
   (when-let [details (seq (remove nil? [nationality (years artist)]))]
     [:p {:class "details"} (str/join ", " details)])
   (when bio [:div {:class "description"} (textile/->hiccup bio)])
   (when (or website instagram)
     [:ul {:class "links"}
      (when website [:li [:a {:href website} "Website"]])
      (when instagram [:li [:a {:href instagram} "Instagram"]])])
   ;; Most artists have one work, which would look lost in a grid of four.
   (grid {:class (str "artist-works" (when (< (count works) 3) " few"))} (map card works))
   (when (seq exhibitions)
     [:section [:h2 "Exhibitions"] (exhibition-list exhibitions)])))

(defn- sort-key [s] (slug (or s "")))

(defn- artist-sort-key [sort-names {:keys [name first-name last-name]}]
  (mapv sort-key [(or (get sort-names name) last-name first-name name) first-name]))

(defn- select [name label all options]
  (into [:select {:name name :aria-label label} [:option {:value ""} all]]
        (for [[value text] options] [:option {:value value} text])))

(defn- works-page [works artists-of]
  (layout
   {:title "Works" :section "Works" :path "/works/"
    :description (str "Search and browse " (count works) " works in the " site-name ".")}
   [:h1 "Works"]
   ;; Filtering needs the script, which shows this form.
   [:form {:id "filters" :hidden true}
    [:input {:type "search" :name "q" :autocomplete "off"
             :placeholder "Search by title, artist or medium"
             :aria-label "Search by title, artist or medium"}]
    (select "category" "Category" "All categories"
            (for [category (sort (distinct (keep :category works)))]
              [(slug category) category]))
    (select "decade" "Decade" "All decades"
            (concat (for [decade (sort (distinct (keep ingest/decade works)))]
                      [(str decade "s") (str decade "s")])
                    (when (some (comp nil? :year) works)
                      [["undated" "Undated"]])))
    [:p
     [:span {:id "status" :role "status"}]
     [:a {:id "clear" :href "/works/" :hidden true} "Clear"]]]
   (grid {:id "works"}
         (for [work works
               :let [artists (artists-of work)]]
           (card work artists
                 {:data-search (search-text work artists)
                  :data-category (some-> (:category work) slug)
                  :data-decade (decade-slug work)})))
   [:script {:src "/works.js"}]))

(defn- home-page
  "The script picks random works from the template before the page is drawn.
  Without JavaScript, visitors get the same evenly spread selection each time."
  [works artists-of]
  (let [works-with-images (filter (comp :sizes first :images) works)
        home-card (fn [work]
                    (card work (artists-of work)
                          {:data-artists (str/join " " (:artist-ids work))}))
        one-per-artist (map first (partition-by :artist-ids works-with-images))
        spacing (max 1 (quot (count one-per-artist) 12))
        fixed (map home-card (take 12 (take-nth spacing one-per-artist)))]
    (layout
     {:path "/"
      :description (str "The art collection of Barry Hoggard and James Wagner: " (count works)
                        " works by " (count (distinct (mapcat :artist-ids works))) " artists.")}
     (grid {:id "selection"} nil)
     (into [:template {:id "all-works"}] (map home-card) works-with-images)
     [:noscript (grid {} fixed)]
     [:script {:src "/home.js"}])))

(defn- artists-page [artists sort-key-of]
  (let [letter #(str/upper-case (subs (first (sort-key-of %)) 0 1))]
    (layout
     {:title "Artists" :section "Artists" :path "/artists/"
      :description (str (count artists) " artists in the " site-name ".")}
     [:h1 "Artists"]
     (for [same-letter (partition-by letter artists)]
       [:section {:class "letter"}
        [:h2 (letter (first same-letter))]
        (into [:ul {:class "artists"}]
              (for [artist same-letter]
                [:li [:a {:href (artist-url artist)} (:name artist)]]))]))))

(defn- check-slugs [artists]
  (doseq [[slug same] (group-by (comp slug :name) artists)
          :when (or (< 1 (count same)) (= "" slug))]
    (throw (ex-info (str "Artists need distinct names for their page addresses. "
                         (count same) " share \"" slug "\": "
                         (str/join ", " (map :id same)))
                    {:slug slug :ids (map :id same)}))))

(defn- markdown->hiccup [file text]
  (let [content (markdown/->hiccup text)]
    ;; The Markdown library shows a warning in the page itself for these.
    (when (str/includes? (pr-str content) "No default renderer")
      (throw (ex-info (str file " contains HTML. Only Markdown is supported.") {})))
    [:div {:class "prose"} content]))

(defn- exhibition-page [{:keys [slug title details year work-ids text] :as exhibition}
                        works artists-of]
  (let [shown (filter (comp (set work-ids) :id) works)]
    (when-let [missing (seq (remove (set (map :id works)) work-ids))]
      (throw (ex-info (str "content/exhibitions/" slug ".md lists work "
                           (str/join ", " missing) ", which isn't public in the export")
                      {:slug slug :missing missing})))
    (layout
     {:title title :path (exhibition-url exhibition) :description (or details (str year))}
     [:h1 title]
     [:p {:class "details"} (or details year)]
     (markdown->hiccup (str "content/exhibitions/" slug ".md") text)
     [:h2 {:class "grid-heading"} "Works"]
     (grid {} (for [work shown] (card work (artists-of work) {}))))))

(defn- about-page
  "The About page, from Markdown that starts with its title."
  [text]
  (let [[_ title] (or (re-find #"\A\s*# +(.+)" text)
                      (throw (ex-info "content/about.md must start with a heading, such as # About"
                                      {})))]
    (layout {:title (str/trim title) :section "About" :path "/about/"
             :description (str "About the " site-name " of Barry Hoggard and James Wagner.")}
            (markdown->hiccup "content/about.md" text))))

(defn site
  "`sort-names` maps artists' full names to the names to file them under, where
  Artwork Archive's last name is wrong. `about` is the About page's Markdown,
  and `exhibitions` are as read by collection.exhibitions."
  [{:keys [works artists]} & [{:keys [sort-names about exhibitions]}]]
  (check-slugs artists)
  (let [artist-by-id (into {} (map (juxt :id identity)) artists)
        artists-of (fn [work] (map artist-by-id (:artist-ids work)))
        sort-key-of (partial artist-sort-key sort-names)
        artists (sort-by sort-key-of artists)
        ;; By artist, then oldest first, with undated works last.
        works (sort-by (juxt (comp sort-key-of first artists-of)
                             #(or (:year %) 9999)
                             (comp sort-key :title)
                             :id)
                       works)
        works-by-artist (reduce (fn [m work]
                                  (reduce #(update %1 %2 (fnil conj []) work)
                                          m (:artist-ids work)))
                                {} works)
        exhibitions-of (fn [works]
                         (filter #(some (set (map :id works)) (:work-ids %)) exhibitions))]
    (into
     {"index.html"
      (home-page works artists-of)
      "404.html"
      (layout {:title "Page not found"} [:h1 "Page not found"]
              [:p [:a {:href "/works/"} "See all works"]])
      "about/index.html"
      (about-page (or about "# About"))
      "works/index.html"
      (works-page works artists-of)
      "artists/index.html"
      (artists-page artists sort-key-of)}
     (concat
      (for [[work neighbours] (with-neighbours works)
            :let [link (fn [work]
                         (when work
                           [(work-url work)
                            (str (:title work) " by "
                                 (str/join ", " (map :name (artists-of work))))]))]]
        [(str (subs (work-url work) 1) "index.html")
         (work-page work (artists-of work) (exhibitions-of [work]) (map link neighbours))])
      (for [exhibition exhibitions]
        [(str (subs (exhibition-url exhibition) 1) "index.html")
         (exhibition-page exhibition works artists-of)])
      (for [[artist neighbours] (with-neighbours artists)
            :let [works (works-by-artist (:id artist))
                  link (fn [artist] (when artist [(artist-url artist) (:name artist)]))]]
        [(str (subs (artist-url artist) 1) "index.html")
         (artist-page artist works (exhibitions-of works) (map link neighbours))])))))

(defn sitemap
  "Lists every page for search engines, given the result of `site`."
  [pages]
  (str "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
       "<urlset xmlns=\"http://www.sitemaps.org/schemas/sitemap/0.9\">\n"
       (str/join (for [file (sort (keys pages))
                       :when (not= "404.html" file)]
                   (str "<url><loc>" site-url "/" (str/replace file #"index\.html$" "")
                        "</loc></url>\n")))
       "</urlset>\n"))
