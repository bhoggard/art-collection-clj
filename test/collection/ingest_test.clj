(ns collection.ingest-test
  (:require [babashka.fs :as fs]
            [clojure.data.csv :as csv]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [collection.fixtures :as f]
            [collection.ingest :as ingest]))

(defn- works [& ms]
  (:works (ingest/collection (apply f/pieces ms) (f/contacts {}))))

(defn- work [m] (first (works m)))

(defn- artist [m]
  (first (:artists (ingest/collection (f/pieces {}) (f/contacts m)))))

(deftest clean-text
  (is (= "a b" (ingest/clean " a\u200b \n  b ")))
  (is (nil? (ingest/clean "  ")))
  (is (nil? (ingest/clean "\u200b")))
  (is (nil? (ingest/clean nil))))

(deftest only-public-works
  (is (= [1 3] (map :id (works {"Piece Id" "1"}
                               {"Piece Id" "2" "Public" ""}
                               {"Piece Id" "3" "Public" "True"}
                               {"Piece Id" "4" "Public" "false"}
                               {"Piece Id" "5" "Public" "unexpected"})))))

(deftest private-data-is-dropped
  (let [result (ingest/collection
                (f/pieces {"Price" "SECRET" "Notes" "SECRET"
                           "Current Location Name" "SECRET"
                           "Purchase Price" "SECRET"
                           "Seller Contact Name" "SECRET"
                           "Additional Files (name | notes | url)" "SECRET"}
                          {"Piece Id" "2" "Public" "" "Name" "SECRET"
                           "Artist Id(s)" "11"
                           "Primary Image Url" "https://example.com/SECRET.jpg"})
                (f/contacts {"Email" "SECRET" "Phone" "SECRET"
                             "Address1" "SECRET" "Notes" "SECRET"}
                            {"Contact Id" "11" "Last Name" "SECRET"}))]
    (is (= 1 (count (:works result))))
    (is (= [10] (map :id (:artists result))))
    (is (not (str/includes? (pr-str result) "SECRET")))))

(deftest work-fields
  (is (= {:id 1 :title "Blue Study" :artist-ids [10]
          :category "Print" :medium "etching" :dimensions "8 x 10 inches"
          :year 1998 :description "Seen in \"a show\":<http://example.com>"
          :provenance "Example Gallery" :acquired 2003 :edition "2 of 5" :signed? true
          :images [{:url "https://example.com/1.jpg" :caption "Front"}
                   {:url "https://example.com/2.jpg" :caption nil}]}
         (work {"Category" "Print" "Medium" " etching " "Height" "8.0" "Width" "10.0"
                "Creation Date" "1998-04"
                "Description" "Seen in \"a show\":<http://example.com>"
                "Provenance Notes" "Example Gallery"
                "Purchase Date" "2003-06-01"
                "Edition" "yes" "Edition Info" "2 of 5" "Signed" "true"
                "Primary Image Url" "https://example.com/1.jpg"
                "Primary Image Caption" "Front"
                "Additional Image 2 URL" "https://example.com/2.jpg"}))))

(deftest missing-optional-fields
  (is (= {:id 1 :title "Blue Study" :artist-ids [10] :category nil :medium nil
          :dimensions nil :year nil :description nil :provenance nil :acquired nil
          :edition nil :signed? false :images []}
         (work {}))))

(deftest categories
  (testing "collage is a category of its own"
    (is (= "Collage" (:category (work {"Category" "Mixed Media"
                                       "Subcategory" "Collage"})))))
  (testing "other subcategories are ignored"
    (is (= "Book" (:category (work {"Category" "Book"
                                    "Subcategory" "Artist's Book"}))))))

(deftest dimensions
  (testing "the override wins"
    (is (= "4 x 6 inches (each)"
           (:dimensions (work {"Height" "4.0" "Width" "6.0"
                               "Dimension Field Override" "4 x 6 inches (each)"})))))
  (testing "fractions are kept and trailing zeros dropped"
    (is (= "6.5625 x 5 x 1.75 inches"
           (:dimensions (work {"Height" "6.5625" "Width" "5.0" "Depth" "1.75"})))))
  (testing "a single measurement doesn't describe a work"
    (is (nil? (:dimensions (work {"Height" "4.0"}))))))

(deftest years
  (is (= 2004 (ingest/parse-year "2004")))
  (is (= 2004 (ingest/parse-year "2004-05-06")))
  (is (nil? (ingest/parse-year "")))
  (is (nil? (ingest/parse-year "20045")))
  (is (nil? (ingest/parse-year "unknown"))))

(deftest artist-fields
  (is (= {:id 10 :first-name "Ada" :last-name "Example" :name "Ada Example"
          :birth-year 1970 :death-year 2020 :nationality "Belgian"
          :website "https://example.com/" :instagram "https://www.instagram.com/ada/"
          :bio "A painter."}
         (artist {"Birth Date" "1970-02-03" "Death Date" "2020"
                  "Nationality" "Belgian" "Website" "https://example.com/"
                  "Instagram URL" "https://www.instagram.com/ada/"
                  "Bio" "A painter."})))
  (testing "one-word names, such as collectives"
    (is (= "Example" (:name (artist {"First Name" ""}))))
    (is (= "Ada" (:name (artist {"Last Name" ""})))))
  (testing "only web links are kept"
    (is (nil? (:website (artist {"Website" "javascript:alert(1)"}))))))

(deftest extra-artist-details
  (let [collection {:works [] :artists [{:id 1 :name "Ada Example" :birth-year 1970 :website nil}
                                        {:id 2 :name "Ben Other" :birth-year nil}]}
        add #(ingest/add-artist-details collection %)]
    (testing "gaps are filled, but the export's own values win"
      (is (= [{:id 1 :name "Ada Example" :birth-year 1970 :website "https://ada.example/"}
              {:id 2 :name "Ben Other" :birth-year nil}]
             (:artists (add {"Ada Example" {:birth-year 1888 :website "https://ada.example/"}})))))
    (testing "mistakes stop the build"
      (is (thrown-with-msg? Exception #"Ada Example.*:web-site" (add {"Ada Example" {:web-site "x"}})))
      (is (thrown-with-msg? Exception #"Ada Example.*:website" (add {"Ada Example" {:website "ada.example"}})))
      (is (thrown-with-msg? Exception #"Ada Example.*:birth-year" (add {"Ada Example" {:birth-year "1970"}}))))
    (testing "unknown names are reported, since a work may have become private"
      (is (str/includes? (with-out-str (add {"Ada Exmaple" {:birth-year 1970}})) "Ada Exmaple")))))

(deftest several-artists
  (let [result (ingest/collection (f/pieces {"Artist Id(s)" "11, 10"})
                                  (f/contacts {} {"Contact Id" "11"}
                                              {"Contact Id" "12"}))]
    (is (= [11 10] (:artist-ids (first (:works result)))))
    (is (= #{10 11} (set (map :id (:artists result)))))))

(deftest unresolved-artists-stop-the-build
  (is (thrown-with-msg? Exception #"artist 99.*work 1"
                        (works {"Artist Id(s)" "99"})))
  (is (thrown-with-msg? Exception #"work 1 has no artist"
                        (works {"Artist Id(s)" ""}))))

(deftest bad-ids-stop-the-build
  (is (thrown-with-msg? Exception #"Piece Id" (works {"Piece Id" "abc"})))
  (is (thrown-with-msg? Exception #"more than once" (works {} {}))))

(deftest columns-are-found-by-name
  (let [reversed (mapv (comp vec reverse) (f/pieces {"Medium" "etching"}))]
    (is (= "etching" (-> (ingest/collection reversed (f/contacts {}))
                         :works first :medium)))))

(deftest missing-columns-stop-the-build
  (testing "pieces"
    (let [rows (update (f/pieces {}) 0 #(replace {"Medium" "Materials"} %))]
      (is (thrown-with-msg? Exception #"PiecesExport.csv.*Medium"
                            (ingest/collection rows (f/contacts {}))))))
  (testing "the Public column"
    (let [rows (update (f/pieces {}) 0 #(replace {"Public" "Visible"} %))]
      (is (thrown-with-msg? Exception #"Public"
                            (ingest/collection rows (f/contacts {}))))))
  (testing "contacts"
    (let [rows (update (f/contacts {}) 0 #(replace {"Bio" "About"} %))]
      (is (thrown-with-msg? Exception #"ContactsExport.csv.*Bio"
                            (ingest/collection (f/pieces {}) rows))))))

(deftest rows-longer-than-the-header
  (is (= 1 (count (:works (ingest/collection
                           (update (f/pieces {}) 1 into ["file" "notes" "url"])
                           (update (f/contacts {}) 1 conj "2026-01-01")))))))

(deftest load-from-disk
  (fs/with-temp-dir [dir {}]
    (with-open [w (io/writer (fs/file dir "PiecesExport.csv"))]
      (.write w "\uFEFF")
      (csv/write-csv w (f/pieces {"Name" "One, \"two\""})))
    (with-open [w (io/writer (fs/file dir "ContactsExport.csv"))]
      (csv/write-csv w (f/contacts {"Last Name" "Exámple"})))
    (let [{:keys [works artists]} (ingest/load-collection dir)]
      (is (= "One, \"two\"" (:title (first works))))
      (is (= "Ada Exámple" (:name (first artists))))))
  (is (thrown-with-msg? Exception #"PiecesExport.csv.*ART_DATA_DIR"
                        (ingest/load-collection "/nonexistent"))))
