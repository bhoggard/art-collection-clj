(ns collection.pages
  "Every page of the site, as a map from file path to HTML."
  (:require [clojure.string :as str]
            [collection.textile :as textile]
            [hiccup2.core :as h])
  (:import (java.text Normalizer Normalizer$Form)))

(def site-name "Hoggard Wagner Collection")

(defn slug [s]
  (-> (Normalizer/normalize s Normalizer$Form/NFD)
      (str/replace #"\p{M}+" "")
      str/lower-case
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

(defn- work-item [work]
  [:li [:a {:href (work-url work)} (:title work)]
   (when (:year work) (str ", " (:year work)))])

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
                          description provenance images]}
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
     (facts "Year" year
            "Medium" medium
            "Dimensions" dimensions
            "Category" category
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
   (into [:ul] (map work-item) works)))

(defn- sort-key [s] (slug (or s "")))

(defn- artist-sort-key [{:keys [first-name last-name]}]
  (mapv sort-key [(or last-name first-name) first-name]))

(defn- check-slugs [artists]
  (doseq [[slug same] (group-by (comp slug :name) artists)
          :when (or (< 1 (count same)) (= "" slug))]
    (throw (ex-info (str "Artists need distinct names for their page addresses. "
                         (count same) " share \"" slug "\": "
                         (str/join ", " (map :id same)))
                    {:slug slug :ids (map :id same)}))))

(defn site [{:keys [works artists]}]
  (check-slugs artists)
  (let [artist-by-id (into {} (map (juxt :id identity)) artists)
        artists-of (fn [work] (map artist-by-id (:artist-ids work)))
        works (sort-by (juxt (comp sort-key :title) :id) works)
        works-by-artist (reduce (fn [m work]
                                  (reduce #(update %1 %2 (fnil conj []) work)
                                          m (:artist-ids work)))
                                {} works)]
    (into
     {"index.html"
      (layout nil [:h1 site-name]
              [:p (str (count works) " works by " (count artists) " artists.")])
      "404.html"
      (layout "Page not found" [:h1 "Page not found"]
              [:p [:a {:href "/works/"} "See all works"]])
      "works/index.html"
      (layout "Works" [:h1 "Works"]
              (into [:ul]
                    (for [work works]
                      (conj (work-item work) " by " (artist-links (artists-of work))))))
      "artists/index.html"
      (layout "Artists" [:h1 "Artists"]
              (into [:ul]
                    (for [artist (sort-by artist-sort-key artists)]
                      [:li [:a {:href (artist-url artist)} (:name artist)]])))}
     (concat
      (for [work works]
        [(str (subs (work-url work) 1) "index.html")
         (work-page work (artists-of work))])
      (for [artist artists]
        [(str (subs (artist-url artist) 1) "index.html")
         (artist-page artist (works-by-artist (:id artist)))])))))
