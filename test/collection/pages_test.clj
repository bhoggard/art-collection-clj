(ns collection.pages-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [collection.fixtures :as f]
            [collection.ingest :as ingest]
            [collection.pages :as pages]))

(defn- site [pieces contacts]
  (pages/site (ingest/collection (apply f/pieces pieces)
                                 (apply f/contacts contacts))))

(deftest slugs
  (is (= "martin-nunez" (pages/slug "Martín Núñez")))
  (is (= "cary-s-leibowitz" (pages/slug "Cary S. Leibowitz")))
  (is (= "o-brien" (pages/slug " O'Brien "))))

(deftest every-page
  (is (= #{"index.html" "404.html" "works/index.html" "artists/index.html" "about/index.html"
           "works/1/index.html" "works/2/index.html"
           "artists/ada-example/index.html"}
         (set (keys (site [{} {"Piece Id" "2"}] [{}]))))))

(deftest work-page
  (let [page (get (site [{"Name" "Blue <Study>" "Medium" "etching"
                          "Creation Date" "1998" "Edition Info" "2 of 5"
                          "Signed" "true"
                          "Description" "At \"a show\":<http://example.com>"
                          "Provenance Notes" "Example Gallery"
                          "Primary Image Url" "https://example.com/1.jpg"}]
                        [{}])
                  "works/1/index.html")]
    (is (str/starts-with? page "<!DOCTYPE html>"))
    (doseq [s ["<h1><cite>Blue &lt;Study&gt;</cite>, 1998</h1>" "etching" "Edition: 2 of 5" "Signed"
               "<a href=\"http://example.com\">a show</a>" "Example Gallery"
               "href=\"/artists/ada-example/\""]]
      (is (str/includes? page s)))
    (testing "links to original images aren't published"
      (is (not (str/includes? page "1.jpg"))))))

(deftest work-images
  (let [work {:id 1 :title "Blue Study" :artist-ids [10]
              :images [{:caption nil
                        :sizes [{:file "7-480.webp" :width 480 :height 320}
                                {:file "7-600.webp" :width 600 :height 400}]}
                       {:caption "Back"
                        :sizes [{:file "8-175.webp" :width 175 :height 125}]}]}
        page (get (pages/site {:works [work]
                               :artists [{:id 10 :name "Ada Example"}]})
                  "works/1/index.html")]
    (doseq [s ["src=\"/images/7-600.webp\""
               "srcset=\"/images/7-480.webp 480w, /images/7-600.webp 600w\""
               "width=\"600\"" "height=\"400\""
               "alt=\"Blue Study by Ada Example\""
               "alt=\"Back\"" "<figcaption>Back</figcaption>"]]
      (is (str/includes? page s) s))
    (testing "only images after the first are lazy"
      (is (= 1 (count (re-seq #"loading=\"lazy\"" page)))))))

(deftest sparse-work-page
  (let [page (get (site [{}] [{}]) "works/1/index.html")]
    (is (not (str/includes? page "<img")))
    (is (str/includes? page "<h1><cite>Blue Study</cite></h1>"))
    (is (not (str/includes? page "Edition")))
    (is (not (str/includes? page "/works/?")))
    (is (not (str/includes? page "Provenance")))))

(deftest artist-page
  (let [page (get (site [{} {"Piece Id" "2" "Name" "Red Study"}]
                        [{"Nationality" "Belgian" "Birth Date" "1970-02-03"
                          "Website" "https://example.com/"}])
                  "artists/ada-example/index.html")]
    (doseq [s ["Ada Example" "Belgian" "born 1970" "https://example.com/"
               "href=\"/works/1/\"" "href=\"/works/2/\""]]
      (is (str/includes? page s)))
    (testing "full birth dates stay private"
      (is (not (str/includes? page "1970-02-03"))))))

(def sizes [{:file "7-480.webp" :width 480 :height 320}
            {:file "7-900.webp" :width 900 :height 600}])

(defn- browse-site [works & [artists options]]
  (pages/site {:works (map-indexed #(merge {:id (inc %1) :title (str "Work " (inc %1))
                                            :artist-ids [10] :images []}
                                           %2)
                                   works)
               :artists (or artists [{:id 10 :name "Ada Example" :first-name "Ada"
                                      :last-name "Example"}])}
              options))

(defn- in-order? [page & strings]
  (let [positions (map #(str/index-of page %) strings)]
    (and (every? some? positions) (apply < positions))))

(deftest works-list
  (let [page (get (browse-site [{:title "Séance’s" :medium "Oil & wax"
                                 :category "Film, Video & New Media" :year 1994
                                 :images [{:sizes sizes}]}
                                {:title "Plain"}])
                  "works/index.html")]
    (testing "cards carry what the filters need"
      (doseq [s ["data-category=\"film-video-new-media\"" "data-decade=\"1990s\""
                 "data-search=\"seances ada example oil wax\""
                 "data-decade=\"undated\"" "src=\"/images/7-480.webp\""]]
        (is (str/includes? page s) s)))
    (testing "every category and decade is offered"
      (doseq [s ["<option value=\"film-video-new-media\">Film, Video &amp; New Media</option>"
                 "<option value=\"1990s\">1990s</option>"
                 "<option value=\"undated\">Undated</option>"
                 "<option value=\"\">All categories</option>"
                 "<option value=\"\">All decades</option>"
                 "aria-label=\"Category\""]]
        (is (str/includes? page s) s)))
    (testing "filters stay hidden until the script runs"
      (is (re-find #"<form[^>]* hidden" page)))))

(deftest thumbnails
  (let [page (get (browse-site [{:images [{:sizes (conj sizes {:file "7-1920.webp" :width 1920
                                                              :height 1280})}]}])
                  "works/index.html")]
    (is (str/includes? page "srcset=\"/images/7-480.webp 480w, /images/7-900.webp 900w\"")
        "the largest size is too big for a grid")
    (testing "the original's size is known, so small images are never enlarged"
      (is (str/includes? page "--w:1920;--h:1280")))
    (testing "the picture repeats the title's link, so it is skipped by keyboards"
      (is (re-find #"<a [^>]*aria-hidden=\"true\"[^>]*><img" page)))))

(deftest site-title
  (let [pages (browse-site [{}])]
    (is (str/includes? (get pages "index.html") "<h1 class=\"site-title\">"))
    (is (str/includes? (get pages "works/index.html") "<p class=\"site-title\">"))
    (testing "the current section is marked"
      (is (re-find #"<a [^>]*aria-current=\"page\"[^>]*>Works</a>"
                   (get pages "works/index.html"))))))

(deftest undated-is-only-offered-when-needed
  (is (not (str/includes? (get (browse-site [{:year 1994}]) "works/index.html")
                          "Undated"))))

(deftest works-are-in-artist-order
  (is (in-order? (get (browse-site [{:title "Late" :artist-ids [11] :year 2001}
                                    {:title "Zed" :artist-ids [11] :year 1999}
                                    {:title "Undated work" :artist-ids [11]}
                                    {:title "Other"}]
                                   [{:id 10 :name "Zoe Abel" :first-name "Zoe" :last-name "Abel"}
                                    {:id 11 :name "Ada Young" :first-name "Ada" :last-name "Young"}])
                      "works/index.html")
                 ">Other<" ">Zed<" ">Late<" ">Undated work<")))

(deftest artists-list
  (let [artists [{:id 10 :name "Lyle Ashton Harris" :first-name "Lyle" :last-name "Ashton Harris"}
                 {:id 11 :name "Ada Baker" :first-name "Ada" :last-name "Baker"}
                 {:id 12 :name "Émile Ébert" :first-name "Émile" :last-name "Ébert"}
                 {:id 13 :name "MTAA" :first-name "MTAA" :last-name nil}]
        page (fn [options] (get (browse-site [{}] artists options) "artists/index.html"))]
    (is (in-order? (page nil) "Ashton Harris" "Ada Baker" "Émile Ébert" "MTAA"))
    (testing "a sort name overrides Artwork Archive's last name"
      (is (in-order? (page {:sort-names {"Lyle Ashton Harris" "Harris"}})
                     "Ada Baker" "Émile Ébert" "Ashton Harris" "MTAA")))
    (testing "letters are headings"
      (is (in-order? (page nil) "<h2>A</h2>" "<h2>B</h2>" "<h2>E</h2>" "<h2>M</h2>")))))

(deftest home-page
  (let [page (get (browse-site [{:images [{:sizes sizes}]} {:title "No picture"}])
                  "index.html")]
    (is (re-find #"<template[^>]*>.*/works/1/.*</template>" page))
    (is (re-find #"<noscript>.*/works/1/.*</noscript>" page))
    (is (not (str/includes? page "See all")))
    (testing "only works with images are picked"
      (is (not (str/includes? page "No picture"))))))

(deftest home-page-artists
  (let [with-image {:images [{:sizes sizes}]}
        page (get (browse-site [with-image with-image (assoc with-image :artist-ids [11])]
                               [{:id 10 :name "Ada Example" :last-name "Example"}
                                {:id 11 :name "Ben Other" :last-name "Other"}])
                  "index.html")
        fixed (second (re-find #"<noscript>(.*)</noscript>" page))]
    (testing "cards name their artist for the script"
      (is (str/includes? page "data-artists=\"10\""))
      (is (str/includes? page "data-artists=\"11\"")))
    (testing "the fixed selection has one work per artist"
      (is (= 2 (count (re-seq #"<li" fixed)))))))

(deftest work-page-links-to-filters
  (let [page (get (browse-site [{:category "Works on Paper" :year 1994}]) "works/1/index.html")]
    (is (str/includes? page "href=\"/works/?category=works-on-paper\""))
    (is (str/includes? page "href=\"/works/?decade=1990s\""))))

(deftest about-page
  (let [about #(get (browse-site [{}] nil {:about %}) "about/index.html")
        page (about "# About us\n\nWe *like* [art](https://example.com) & <3.\n\n- One")]
    (doseq [s ["About us</h1>" "<em>like</em>" "href=\"https://example.com\""
               "<li>One</li>" "<title>About us |" "aria-current=\"page\""]]
      (is (str/includes? page s) s))
    (testing "every page links to it, once it exists"
      (is (str/includes? (get (browse-site [{}] nil {:about "# About"}) "index.html")
                         "href=\"/about/\"")))
    (testing "a missing heading or raw HTML stops the build"
      (is (thrown-with-msg? Exception #"start with a heading" (about "Hello")))
      (is (thrown-with-msg? Exception #"HTML" (about "# A\n\n<b>x</b>"))))))

(deftest exhibitions
  (let [exhibition {:slug "lines" :title "Lines" :year 2012 :details "A Gallery"
                    :work-ids [2] :text "Some *text*."}
        build #(browse-site [{:title "Not shown"} {:title "Shown"}] nil {:exhibitions [%]})
        pages (build exhibition)]
    (testing "the exhibition's page"
      (let [page (get pages "exhibitions/lines/index.html")]
        (doseq [s ["<h1>Lines</h1>" "A Gallery" "<em>text</em>" "href=\"/works/2/\""]]
          (is (str/includes? page s) s))
        (is (not (str/includes? page "Not shown")))))
    (testing "artworks refer to it"
      (is (re-find #"Exhibitions</h2>.*href=\"/exhibitions/lines/\".*Lines.*2012"
                   (get pages "works/2/index.html")))
      (is (not (str/includes? (get pages "works/1/index.html") "Exhibitions"))))
    (testing "a work that isn't on the site stops the build"
      (is (thrown-with-msg? Exception #"lines.md lists work 9"
                            (build (assoc exhibition :work-ids [2 9])))))))

(deftest artist-links-and-exhibitions
  (let [page (get (browse-site [{}] [{:id 10 :name "Ada Example" :last-name "Example"
                                      :website "https://ada.example/"
                                      :instagram "https://www.instagram.com/ada/"}]
                               {:exhibitions [{:slug "lines" :title "Lines" :year 2012
                                               :work-ids [1] :text ""}]})
                  "artists/ada-example/index.html")]
    (doseq [s ["<a href=\"https://ada.example/\">Website</a>"
               "<a href=\"https://www.instagram.com/ada/\">Instagram</a>"
               "href=\"/exhibitions/lines/\""]]
      (is (str/includes? page s) s)))
  (let [page (get (browse-site [{}]) "artists/ada-example/index.html")]
    (is (not (re-find #"Website|Instagram|Exhibitions" page)))))

(deftest previous-and-next
  (let [artists [{:id 10 :name "Ada Abel" :last-name "Abel"}
                 {:id 11 :name "Ben Baker" :last-name "Baker"}
                 {:id 12 :name "Cy Cole" :last-name "Cole"}]
        pages (browse-site [{:title "Three" :artist-ids [12]}
                            {:title "One"}
                            {:title "Two" :artist-ids [11]}]
                           artists)
        link (fn [page rel]
               (second (or (re-find (re-pattern (str "<a [^>]*href=\"([^\"]+)\"[^>]*rel=\"" rel "\"")) page)
                           (re-find (re-pattern (str "<a [^>]*rel=\"" rel "\"[^>]*href=\"([^\"]+)\"")) page))))]
    (testing "artists follow the artist list"
      (let [page (get pages "artists/ben-baker/index.html")]
        (is (= ["/artists/ada-abel/" "/artists/cy-cole/"] [(link page "prev") (link page "next")]))
        (is (str/includes? page "aria-label=\"Next artist: Cy Cole\""))))
    (testing "works follow the works list"
      (let [page (get pages "works/3/index.html")]
        (is (= ["/works/2/" "/works/1/"] [(link page "prev") (link page "next")]))
        (is (str/includes? page "aria-label=\"Previous work: One by Ada Abel\""))))
    (testing "the ends have one link"
      (is (nil? (link (get pages "artists/ada-abel/index.html") "prev")))
      (is (nil? (link (get pages "works/1/index.html") "next"))))))

(deftest acquisition-year
  (let [pages (browse-site [{:provenance "Example Gallery" :acquired 2003}
                            {:acquired 2004}
                            {:provenance "Gift"}])
        page #(get pages (str "works/" % "/index.html"))]
    (is (re-find #"Provenance</h2>.*Example Gallery.*Acquired 2003" (page 1)))
    (is (re-find #"Provenance</h2>.*Acquired 2004" (page 2)))
    (is (not (str/includes? (page 3) "Acquired")))))

(deftest sharing
  (let [pages (browse-site [{:title "Blue <Study>" :medium "etching" :year 1998
                             :images [{:sizes (conj sizes {:file "7-1920.webp" :width 1920 :height 1280})}]}
                            {:title "No picture"}])
        work (get pages "works/1/index.html")
        base "https://www.hoggardwagner.org"
        property (fn [page name]
                   (second (re-find (re-pattern (str "<meta (?:content=\"([^\"]*)\" property=\"" name "\")")) page)))]
    (is (= "Blue &lt;Study&gt; by Ada Example" (property work "og:title")))
    (is (= "etching, 1998. Hoggard Wagner Collection." (property work "og:description")))
    (is (= (str base "/works/1/") (property work "og:url")))
    (is (= (str base "/images/7-900.webp") (property work "og:image"))
        "big enough to look good, without being the largest file")
    (is (str/includes? work (str "<link href=\"" base "/works/1/\" rel=\"canonical\">")))
    (testing "pages without an image use the site's card"
      (doseq [path ["works/2/index.html" "index.html" "about/index.html"]]
        (is (= (str base "/share.png") (property (get pages path) "og:image")) path)))
    (testing "an artist is shown by a work"
      (is (= (str base "/images/7-900.webp")
             (property (get pages "artists/ada-example/index.html") "og:image"))))))

(deftest sitemap
  (let [pages (browse-site [{}])
        xml (pages/sitemap pages)]
    (doseq [path ["/" "/works/" "/works/1/" "/artists/ada-example/" "/about/"]]
      (is (str/includes? xml (str "<loc>https://www.hoggardwagner.org" path "</loc>")) path))
    (is (not (str/includes? xml "404")))
    (is (= (dec (count pages)) (count (re-seq #"<url>" xml))))))

(deftest artist-years
  (is (= "1970–2020" (pages/years {:birth-year 1970 :death-year 2020})))
  (is (= "died 2020" (pages/years {:death-year 2020})))
  (is (nil? (pages/years {}))))

(deftest clashing-artist-names-stop-the-build
  (is (thrown-with-msg? Exception #"ada-example"
                        (site [{} {"Piece Id" "2" "Artist Id(s)" "11"}]
                              [{} {"Contact Id" "11"}]))))
