(ns collection.textile
  "Converts the markup found in Artwork Archive text fields to Hiccup.

  Old records use Textile and newer ones use HTML links, sometimes both. Only
  links, italics and an opening block quote are supported. Anything else stays
  as text, which Hiccup escapes."
  (:require [clojure.string :as str]))

(def ^:private markup
  (re-pattern
   (str "(?i)<a\\s[^>]*?href=\"([^\"]*)\"[^>]*>(.*?)</a>"           ; 1 url, 2 text
        "|\"([^\"]+)\":<(https?://[^>\\s]+)>"                       ; 3 text, 4 url
        "|\"([^\"]+)\":(https?://\\S+?)(?=[.,;:!?)]*(?:\\s|$))"     ; 5 text, 6 url
        "|<(https?://[^>\\s]+)>"                                    ; 7 url
        "|(?<![\\w])_(?=\\S)([^_]+?)(?<=\\S)_(?!\\w)")))            ; 8 italic

(defn- link [url text]
  (let [url (str/trim (str/replace url "&amp;" "&"))]
    (if (re-find #"(?i)^https?://" url)
      [:a {:href url} text]
      text)))

(defn- ->node [[_ html-url html-text text1 url1 text2 url2 bare-url italic]]
  (cond
    html-url (link html-url html-text)
    url1 (link url1 text1)
    url2 (link url2 text2)
    bare-url (link bare-url bare-url)
    italic [:em italic]))

(defn- inline [s]
  (let [matcher (re-matcher markup s)]
    (loop [position 0, nodes []]
      (if (.find matcher)
        (recur (.end matcher)
               (conj nodes
                     (subs s position (.start matcher))
                     (->node (re-groups matcher))))
        (seq (remove #(= "" %) (conj nodes (subs s position))))))))

(defn ->hiccup
  "A sequence of Hiccup nodes, or nil when there is no text."
  [s]
  (when s
    (let [s (str/replace s "\\_" "_")]
      (if-let [[_ quoted] (re-matches #"(?s)bq\. (.*)" s)]
        (list [:blockquote (inline quoted)])
        (inline s)))))
