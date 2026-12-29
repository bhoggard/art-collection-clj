(ns collection.exhibitions-test
  (:require [clojure.test :refer [deftest is testing]]
            [collection.exhibitions :as exhibitions]))

(def file
  "---
title: Lines: Works on Paper
year: 2012
details: A Gallery, Brooklyn
works:
- 12 Ada Example, Blue Study
- 34 Ben Other, 100 Lines
---

Some *text*.
")

(deftest parsing
  (is (= {:slug "lines" :title "Lines: Works on Paper" :year 2012
          :details "A Gallery, Brooklyn" :work-ids [12 34] :text "Some *text*."}
         (exhibitions/parse "lines" file)))
  (testing "details are optional"
    (is (nil? (:details (exhibitions/parse "x" "---\ntitle: A\nyear: 2012\nworks:\n- 1\n---\n"))))))

(deftest mistakes-stop-the-build
  (doseq [[text problem] {"Just text" #"lines.md must start"
                          "---\nyear: 2012\nworks:\n- 1\n---\n" #"title"
                          "---\ntitle: A\nyear: soon\nworks:\n- 1\n---\n" #"year"
                          "---\ntitle: A\nyear: 2012\n---\n" #"works"
                          "---\ntitle: A\nyear: 2012\nworks:\n- Blue Study\n---\n" #"Blue Study"}]
    (is (thrown-with-msg? Exception problem (exhibitions/parse "lines" text)))))
