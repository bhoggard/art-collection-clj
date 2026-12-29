(ns collection.check-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [collection.check :as check]
            [collection.fixtures :as f]
            [collection.images-test :as images-test]))

(def pieces
  (f/pieces {} {"Piece Id" "2" "Public" ""
                "Primary Image Url" "https://example.com/private.jpg"}))

(def contacts
  (f/contacts {} {"Contact Id" "11" "Email" "someone@example.com"
                  "Phone" "(212) 555-0142" "Address1" "12 O'Hara Street"}))

(def good
  {"index.html" "<a href=\"/works/1/\">x</a><link href=\"/site.css\">"
   "works/1/index.html" "<a href=\"/\">home</a> <a href=\"https://example.com\">x</a>"
   "site.css" ""})

(defn- problems [files] (check/problems files pieces contacts))

(defn- caught? [re text]
  (some #(re-find re %) (problems (assoc good "works/1/index.html" text))))

(deftest a-good-site
  (is (empty? (problems good))))

(deftest private-contact-details
  (is (caught? #"Email" "write to Someone@example.com"))
  (is (caught? #"Phone" "call 212.555.0142"))
  (is (caught? #"Phone" "call +1 212 555 0142"))
  (is (caught? #"Address1" "at 12 O&apos;Hara Street"))
  (testing "the message doesn't repeat the private value"
    (is (not-any? #(str/includes? % "someone@")
                  (problems (assoc good "index.html" "someone@example.com"))))))

(deftest works-that-are-not-public
  (is (some #(re-find #"work 2 isn't public" %)
            (problems (assoc good "works/2/index.html" ""))))
  (is (caught? #"image of work 2" "<img src=\"https://example.com/private.jpg\">")))

(deftest original-images
  (is (caught? #"original image"
               "<img src=\"https://www.artworkarchive.com/images/original?token=x\">"))
  (is (caught? #"original image"
               "<img src=\"https://assets.artworkarchive.com/image/upload/x.jpg\">")))

(deftest public-works-without-a-page
  (is (some #(re-find #"work 1 has no page" %)
            (problems (dissoc good "works/1/index.html")))))

(deftest links
  (is (caught? #"broken link /works/9/" "<a href=\"/works/9/\">x</a>"))
  (is (caught? #"broken link /x.png" "<img src=\"/x.png\">"))
  (is (caught? #"unsafe link" "<a href=\"javascript:alert(1)\">x</a>"))
  (is (not (caught? #"unsafe link" "<a href=\"mailto:hello@example.org\">x</a>")))
  (testing "queries and fragments are ignored"
    (is (not (caught? #"broken" "<a href=\"/works/1/?a=b#c\">x</a>")))))

(deftest image-files
  (let [url #(images-test/token-url %)
        pieces (f/pieces {"Primary Image Url" (url 7)}
                         {"Piece Id" "2" "Public" "" "Primary Image Url" (url 8)})
        problems #(check/problems (merge good %) pieces contacts)]
    (is (empty? (problems {"images/7-480.webp" ""})))
    (is (some #(re-find #"images/8-480.webp.*public" %)
              (problems {"images/8-480.webp" ""})))
    (is (some #(re-find #"images/x.webp" %) (problems {"images/x.webp" ""})))))

(deftest srcset-links
  (is (caught? #"broken link /images/9.webp"
               "<img src=\"/site.css\" srcset=\"/site.css 1w, /images/9.webp 2w\">")))

(deftest addresses-on-the-final-site
  (is (not (caught? #"broken" "<link href=\"https://www.hoggardwagner.org/works/1/\">")))
  (is (caught? #"broken link /works/9/" "<link href=\"https://www.hoggardwagner.org/works/9/\">"))
  (is (caught? #"broken link /images/9.webp"
               "<meta content=\"https://www.hoggardwagner.org/images/9.webp\" property=\"og:image\">")))

(deftest redirect-targets
  (let [problems #(problems (assoc good "_redirects" %))]
    (is (empty? (problems "/old /works/1/ 301\n/about-us /#top 301\n/index.php/* /:splat 301")))
    (is (some #(re-find #"_redirects: broken link /works/9/" %)
              (problems "/old /works/9/ 301")))))

(deftest unconverted-markup
  (is (caught? #"unconverted" "&lt;a href=&quot;http://example.com&quot;&gt;"))
  (is (caught? #"unconverted" "&quot;show&quot;:http://example.com")))
