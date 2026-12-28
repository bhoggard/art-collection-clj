(ns collection.test-runner
  (:require [clojure.test :as t]))

(def test-namespaces
  '[collection.ingest-test
    collection.report-test])

(defn run []
  (apply require test-namespaces)
  (let [{:keys [fail error]} (apply t/run-tests test-namespaces)]
    (when (pos? (+ fail error))
      (System/exit 1))))
