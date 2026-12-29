(ns collection.test-runner
  (:require [clojure.test :as t]))

(def test-namespaces
  '[collection.check-test
    collection.exhibitions-test
    collection.images-test
    collection.ingest-test
    collection.pages-test
    collection.redirects-test
    collection.report-test
    collection.textile-test])

(defn run []
  (apply require test-namespaces)
  (let [{:keys [fail error]} (apply t/run-tests test-namespaces)]
    (when (pos? (+ fail error))
      (System/exit 1))))
