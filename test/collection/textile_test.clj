(ns collection.textile-test
  (:require [clojure.test :refer [deftest is testing]]
            [collection.textile :as textile]
            [hiccup2.core :as h]))

(defn- html [s] (str (h/html (textile/->hiccup s))))

(deftest plain-text
  (is (= "Oil &amp; wax, 5 &lt; 6" (html "Oil & wax, 5 < 6")))
  (is (= "" (html nil))))

(deftest html-links
  (is (= "A <a href=\"http://example.com/a?b=1&amp;c=2\">show</a>."
         (html "A <a href=\"http://example.com/a?b=1&c=2\">show</a>.")))
  (is (= "<a href=\"http://example.com/\">x</a>"
         (html "<a class=\"y\" href=\"http://example.com/\" target=\"_blank\">x</a>"))))

(deftest textile-links
  (is (= "The <a href=\"http://example.com/a_b_c\">big show</a>."
         (html "The \"big show\":<http://example.com/a_b_c>.")))
  (is (= "The <a href=\"http://example.com/1\">show</a> in 2005"
         (html "The \"show\":http://example.com/1 in 2005")))
  (testing "punctuation after a bare link isn't part of it"
    (is (= "(<a href=\"http://example.com/1\">show</a>)."
           (html "(\"show\":http://example.com/1)."))))
  (testing "ordinary quotes nearby are left alone"
    (is (= "The &quot;A&quot; print, a <a href=\"http://example.com\">copy</a>"
           (html "The \"A\" print, a \"copy\":<http://example.com>")))))

(deftest bare-links
  (is (= "See <a href=\"http://example.com/bh.html\">http://example.com/bh.html</a> now"
         (html "See <http://example.com/bh.html> now"))))

(deftest unsafe-links-become-text
  (is (= "x" (html "<a href=\"javascript:alert(1)\">x</a>")))
  (is (= "&lt;script&gt;alert(1)&lt;/script&gt;" (html "<script>alert(1)</script>")))
  (is (= "<a href=\"http://example.com\">&lt;b&gt;x</a>"
         (html "<a href=\"http://example.com\"><b>x</a>"))))

(deftest italics
  (is (= "from <em>No Time</em>" (html "from _No Time_")))
  (testing "Artwork Archive escapes some underscores"
    (is (= "from <em>No Time</em>" (html "from \\_No Time\\_")))
    (is (= "Inv. EMO-001_05" (html "Inv. EMO-001\\_05"))))
  (is (= "a_b_c" (html "a_b_c"))))

(deftest block-quotes
  (is (= "<blockquote>Be <em>kind</em></blockquote>" (html "bq. Be _kind_"))))
