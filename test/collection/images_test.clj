(ns collection.images-test
  (:require [cheshire.core :as json]
            [clojure.test :refer [deftest is testing]]
            [collection.images :as images])
  (:import (java.util Base64)))

(defn token-url [id]
  (let [token (.encodeToString (Base64/getEncoder)
                               (.getBytes (json/generate-string {:_rails {:data id :pur "x"}})))]
    (str "https://www.artworkarchive.com/images/original?token=" token "--0a1b2c")))

(deftest image-ids
  (is (= 6215389 (images/image-id (token-url 6215389))))
  (testing "percent-encoded padding"
    (is (= 62153 (images/image-id (clojure.string/replace (token-url 62153) "=--" "%3D--")))))
  (doseq [url ["https://example.com/1.jpg"
               "https://www.artworkarchive.com/images/original?token=nonsense--0a"]]
    (is (thrown-with-msg? Exception #"image ID" (images/image-id url)))))

(deftest target-sizes
  (is (= [480 960 1920] (images/target-sizes 5000)))
  (is (= [480 960 1200] (images/target-sizes 1200)))
  (testing "small images are never enlarged"
    (is (= [175] (images/target-sizes 175)))
    (is (= [480] (images/target-sizes 480)))))

(deftest attaching-resized-images
  (let [sizes [{:file "7-480.webp" :width 480 :height 320}]
        collection {:artists []
                    :works [{:id 1 :images [{:url (token-url 7) :caption "Front"}]}
                            {:id 2 :images []}]}]
    (is (= [{:id 1 :images [{:caption "Front" :sizes sizes}]}
            {:id 2 :images []}]
           (:works (images/attach collection {7 sizes}))))
    (is (thrown-with-msg? Exception #"bb images" (images/attach collection {})))))

(defn- webp [chunk flags]
  (byte-array (concat (.getBytes "RIFF0000WEBP") (.getBytes chunk) [10 0 0 0 flags 0 0 0])))

(deftest metadata
  (is (not (images/metadata? (webp "VP8 " 0))))
  (testing "transparency isn't metadata"
    (is (not (images/metadata? (webp "VP8X" 0x10)))))
  (is (images/metadata? (webp "VP8X" 0x08)))
  (is (images/metadata? (webp "VP8X" 0x04))))
