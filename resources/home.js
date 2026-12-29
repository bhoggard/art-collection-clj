// Shows a random selection of works, different on every load.
(() => {
  const count = 12
  const cards = [...document.querySelector('#all-works').content.children]
  const selection = document.querySelector('#selection')
  for (let i = 0; i < count && cards.length > 0; i++) {
    const [card] = cards.splice(Math.floor(Math.random() * cards.length), 1)
    selection.append(card.cloneNode(true))
  }
})()
