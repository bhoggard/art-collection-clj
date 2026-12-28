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
  (is (= #{"index.html" "404.html" "works/index.html" "artists/index.html"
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
    (doseq [s ["<h1>Blue &lt;Study&gt;</h1>" "etching" "1998" "2 of 5" "Signed"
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
    (is (not (str/includes? page "<dt>")))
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

(deftest artist-years
  (is (= "1970–2020" (pages/years {:birth-year 1970 :death-year 2020})))
  (is (= "died 2020" (pages/years {:death-year 2020})))
  (is (nil? (pages/years {}))))

(deftest clashing-artist-names-stop-the-build
  (is (thrown-with-msg? Exception #"ada-example"
                        (site [{} {"Piece Id" "2" "Artist Id(s)" "11"}]
                              [{} {"Contact Id" "11"}]))))
