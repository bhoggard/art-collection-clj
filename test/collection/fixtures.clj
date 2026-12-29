(ns collection.fixtures
  "Builds small CSV exports from invented data. Never put real records here.")

(def piece-header
  ["Piece Id" "Name" "Artist First" "Artist Last" "Artist Id(s)" "Category" "Subcategory"
   "Medium"
   "Height" "Width" "Depth" "Dimension Field Override" "Price" "Creation Date"
   "Description" "Notes" "Signed" "Current Location Name" "Provenance Notes"
   "Edition" "Edition Info" "Purchase Date" "Purchase Price" "Seller Contact Name"
   "Primary Image Url" "Primary Image Caption"
   "Additional Image 1 URL" "Additional Image 1 Caption"
   "Additional Image 2 URL" "Additional Image 2 Caption"
   "Public" "Additional Files (name | notes | url)"])

(def contact-header
  ["Contact Id" "First Name" "Last Name" "Email" "Phone" "Website" "Birth Date"
   "Death Date" "Nationality" "Instagram URL" "Address1" "Bio" "Notes" "Date Added"])

(defn row [header m]
  (when-let [unknown (seq (remove (set header) (keys m)))]
    (throw (ex-info "Fixture uses unknown columns" {:columns unknown})))
  (mapv #(get m % "") header))

(defn piece [m]
  (row piece-header (merge {"Piece Id" "1" "Name" "Blue Study"
                            "Artist Id(s)" "10" "Public" "true"}
                           m)))

(defn contact [m]
  (row contact-header (merge {"Contact Id" "10" "First Name" "Ada"
                              "Last Name" "Example"}
                             m)))

(defn pieces [& ms] (into [piece-header] (map piece) ms))
(defn contacts [& ms] (into [contact-header] (map contact) ms))
