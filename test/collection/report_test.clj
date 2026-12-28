(ns collection.report-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [collection.fixtures :as f]
            [collection.ingest :as ingest]
            [collection.report :as report]))

(def sample
  (ingest/collection
   (f/pieces {"Piece Id" "1" "Category" "Print" "Creation Date" "1998"
              "Primary Image Url" "https://example.com/1.jpg"}
             {"Piece Id" "2" "Name" "Red Study"}
             {"Piece Id" "3" "Public" ""})
   (f/contacts {})))

(deftest summary
  (is (= {:works 2 :artists 1 :images 1
          :categories {"Print" 1 nil 1}
          :decades {1990 1 nil 1}
          :no-image [2] :no-year [2] :no-category [2]}
         (-> (report/summary sample)
             (update :no-image #(map :id %))
             (update :no-year #(map :id %))
             (update :no-category #(map :id %))))))

(deftest text
  (let [out (report/text sample)]
    (is (str/includes? out "Red Study"))
    (is (str/includes? out "1990s"))))
