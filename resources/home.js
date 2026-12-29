// Shows a random selection of works, different on every load, with no more than
// one work by any artist.
(() => {
  const count = 12
  const cards = [...document.querySelector('#all-works').content.children]
  const selection = document.querySelector('#selection')
  const shown = new Set()

  while (selection.children.length < count && cards.length > 0) {
    const [card] = cards.splice(Math.floor(Math.random() * cards.length), 1)
    const artists = card.dataset.artists.split(' ')
    if (artists.some((artist) => shown.has(artist))) continue
    artists.forEach((artist) => shown.add(artist))
    selection.append(card.cloneNode(true))
  }
})()
