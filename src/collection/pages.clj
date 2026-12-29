(ns collection.pages
  "Every page of the site, as a map from file path to HTML."
  (:require [clojure.string :as str]
            [collection.ingest :as ingest]
            [collection.textile :as textile]
            [hiccup2.core :as h])
  (:import (java.text Normalizer Normalizer$Form)))

(def site-name "Hoggard Wagner Collection")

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
(defn artist-url [{:keys [name]}] (str "/artists/" (slug name) "/"))

(defn years [{:keys [birth-year death-year]}]
  (cond
    (and birth-year death-year) (str birth-year "–" death-year)
    birth-year (str "born " birth-year)
    death-year (str "died " death-year)))

(defn- layout [title & body]
  (str "<!DOCTYPE html>\n"
       (h/html {:mode :html}
         [:html {:lang "en"}
          [:head
           [:meta {:charset "utf-8"}]
           [:meta {:name "viewport" :content "width=device-width, initial-scale=1"}]
           [:title (if title (str title " | " site-name) site-name)]
           [:link {:rel "stylesheet" :href "/site.css"}]]
          [:body
           [:header
            [:a {:href "/"} site-name]
            [:nav [:a {:href "/works/"} "Works"] " " [:a {:href "/artists/"} "Artists"]]]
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

(defn- thumbnail [{:keys [images]}]
  (if-let [{:keys [file width height]} (first (:sizes (first images)))]
    ;; The title is next to it, so the image needs no description.
    [:img {:src (str "/images/" file) :width width :height height
           :alt "" :loading "lazy"}]
    [:span {:class "no-image"} "No image"]))

(defn- card
  "One work in a grid. Artists are left out on their own pages."
  ([work] (card work nil {}))
  ([work artists attributes]
   [:li attributes
    [:a {:href (work-url work)} (thumbnail work) [:cite (:title work)]]
    (when artists [:span (artist-links artists)])
    (when (:year work) [:span (:year work)])]))

(defn- grid [attributes cards]
  (into [:ul (update attributes :class #(str/join " " (remove nil? ["grid" %])))] cards))

(defn- facts
  "A definition list of label and value pairs, leaving out empty values."
  [& pairs]
  (let [pairs (filter second (partition 2 pairs))]
    (when (seq pairs)
      (into [:dl] (mapcat (fn [[label value]] [[:dt label] [:dd value]])) pairs))))

(defn- image
  "One image, with sizes for the browser to choose from. The width and height go
  to the stylesheet too, so the page doesn't jump as images load."
  [{:keys [sizes caption]} description first?]
  (let [url #(str "/images/" (:file %))
        {:keys [width height] :as largest} (peek sizes)]
    [:figure
     [:img (cond-> {:src (url largest)
                    :srcset (str/join ", " (map #(str (url %) " " (:width %) "w") sizes))
                    :sizes (str "min(" width "px, 100vw - 2rem, 58rem)")
                    :width width
                    :height height
                    :style (str "--w:" width ";--h:" height)
                    :alt (or caption description)}
             (not first?) (assoc :loading "lazy"))]
     (when caption [:figcaption caption])]))

(defn- work-page [{:keys [title medium dimensions year edition signed? category
                          description provenance images]
                   :as work}
                  artists]
  (let [by (str title " by " (str/join ", " (map :name artists)))]
    (layout
     by
     [:h1 title]
     [:p (artist-links artists)]
     ;; Images without :sizes still point at the original, so never show those.
     (map #(image %1 by %2)
          (filter :sizes images)
          (cons true (repeat false)))
     (facts "Year" (when year
                    [:a {:href (str "/works/?decade=" (decade-slug work))} year])
            "Medium" medium
            "Dimensions" dimensions
            "Category" (when category
                        [:a {:href (str "/works/?category=" (slug category))} category])
            "Edition" edition
            "Signed" (when signed? "Yes"))
     (when description
       [:section [:h2 "About this work"] [:div (textile/->hiccup description)]])
     (when provenance
       [:section [:h2 "Provenance"] [:div (textile/->hiccup provenance)]]))))

(defn- artist-page [{:keys [name nationality website bio] :as artist} works]
  (layout
   name
   [:h1 name]
   (when-let [details (seq (remove nil? [nationality (years artist)]))]
     [:p (str/join ", " details)])
   (when website [:p [:a {:href website} "Website"]])
   (when bio [:div (textile/->hiccup bio)])
   [:h2 "Works"]
   (grid {} (map card works))))

(defn- sort-key [s] (slug (or s "")))

(defn- artist-sort-key [sort-names {:keys [name first-name last-name]}]
  (mapv sort-key [(or (get sort-names name) last-name first-name name) first-name]))

(defn- select [name label options]
  [:label label " "
   (into [:select {:name name} [:option {:value ""} "All"]]
         (for [[value text] options] [:option {:value value} text]))])

(defn- works-page [works artists-of]
  (layout
   "Works"
   [:h1 "Works"]
   ;; Filtering needs the script, which shows this form.
   [:form {:id "filters" :hidden true}
    [:label "Search " [:input {:type "search" :name "q" :autocomplete "off"}]]
    (select "category" "Category"
            (for [category (sort (distinct (keep :category works)))]
              [(slug category) category]))
    (select "decade" "Decade"
            (concat (for [decade (sort (distinct (keep ingest/decade works)))]
                      [(str decade "s") (str decade "s")])
                    (when (some (comp nil? :year) works)
                      [["undated" "Undated"]])))
    [:span {:id "status" :role "status"}]
    [:a {:id "clear" :href "/works/" :hidden true} "Clear"]]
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
     nil
     [:h1 site-name]
     (grid {:id "selection" :class "home"} nil)
     (into [:template {:id "all-works"}] (map home-card) works-with-images)
     [:noscript (grid {:class "home"} fixed)]
     [:script {:src "/home.js"}]
     [:p [:a {:href "/works/"} (str "See all " (count works) " works")]])))

(defn- artists-page [artists sort-key-of]
  (let [letter #(str/upper-case (subs (first (sort-key-of %)) 0 1))]
    (layout
     "Artists"
     [:h1 "Artists"]
     (for [same-letter (partition-by letter artists)]
       [:section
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

(defn site
  "`sort-names` maps artists' full names to the names to file them under, where
  Artwork Archive's last name is wrong."
  [{:keys [works artists]} & [{:keys [sort-names]}]]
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
                                {} works)]
    (into
     {"index.html"
      (home-page works artists-of)
      "404.html"
      (layout "Page not found" [:h1 "Page not found"]
              [:p [:a {:href "/works/"} "See all works"]])
      "works/index.html"
      (works-page works artists-of)
      "artists/index.html"
      (artists-page artists sort-key-of)}
     (concat
      (for [work works]
        [(str (subs (work-url work) 1) "index.html")
         (work-page work (artists-of work))])
      (for [artist artists]
        [(str (subs (artist-url artist) 1) "index.html")
         (artist-page artist (works-by-artist (:id artist)))])))))
