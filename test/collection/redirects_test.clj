(ns collection.redirects-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [collection.redirects :as redirects]))

(def collection
  {:works [{:id 500}] :artists [{:id 10 :name "Ada Example"}]})

(defn- rules [old]
  (str/split-lines (redirects/text collection [{:slug "lines"}] old)))

(deftest old-pages
  (let [lines (rules {:works {1105 500, 1106 999}
                      :works-by {1200 "Ada Example", 1201 "Gone Away"}
                      :artists {81 "Ada Example", 82 "Gone Away"}})
        line? (set lines)]
    (is (line? "/Detail/objects/1105 /works/500/ 301"))
    (is (line? "/Detail/objects/1200 /artists/ada-example/ 301"))
    (is (line? "/Detail/entities/81 /artists/ada-example/ 301"))
    (is (line? "/Detail/occurrences/lines /exhibitions/lines/ 301"))
    (testing "works and artists that have left the site fall back to the lists"
      (is (not-any? #(re-find #"/(1106|1201|82) " %) lines))
      (is (line? "/Detail/objects/* /works/ 301"))
      (is (line? "/Detail/entities/* /artists/ 301")))
    (testing "patterns come last, or they would win over single pages"
      (is (apply <= (map #(if (str/includes? % "*") 1 0) lines))))))

(deftest cloudflare-limits
  (is (thrown-with-msg? Exception #"2,000"
                        (rules {:works (zipmap (range 2001) (repeat 500))}))))
