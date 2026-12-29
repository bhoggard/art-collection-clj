// Search and filters for the works page. Every work is already in the page, so
// this only shows and hides cards. The address holds the current filters, which
// makes a filtered view shareable and restores it when you come Back.
(() => {
  const form = document.querySelector('#filters')
  const status = document.querySelector('#status')
  const clear = document.querySelector('#clear')
  const fields = ['category', 'decade']

  // Must match search-text in pages.clj.
  const normalize = (text) =>
    text
      .normalize('NFD')
      .replace(/\p{M}+/gu, '')
      .toLowerCase()
      .replace(/['’]/g, '')
      .replace(/[^\p{L}\p{N}]+/gu, ' ')
      .trim()

  const cards = [...document.querySelectorAll('#works > li')].map((element) => ({
    element,
    search: element.dataset.search,
    category: element.dataset.category,
    decade: element.dataset.decade,
  }))

  // Every word has to match, in any order.
  const matches = (card, words, filters) =>
    words.every((word) => card.search.includes(word)) &&
    fields.every((field) => !filters[field] || card[field] === filters[field])

  const apply = () => {
    const words = normalize(form.elements.q.value).split(' ')
    const filters = Object.fromEntries(fields.map((f) => [f, form.elements[f].value]))

    let shown = 0
    for (const card of cards) {
      const show = matches(card, words, filters)
      card.element.hidden = !show
      if (show) shown++
    }

    // Each count is what choosing that option would show.
    for (const field of fields) {
      const others = cards.filter((card) => matches(card, words, { ...filters, [field]: '' }))
      for (const option of form.elements[field].options) {
        const count = option.value
          ? others.filter((card) => card[field] === option.value).length
          : others.length
        option.dataset.label ??= option.textContent
        option.textContent = `${option.dataset.label} (${count})`
        option.disabled = count === 0 && !option.selected
      }
    }

    status.textContent =
      shown === 0 ? 'No works match.' : `${shown} ${shown === 1 ? 'work' : 'works'}`
    clear.hidden = !form.elements.q.value && fields.every((field) => !filters[field])
  }

  const saveToAddress = () => {
    const query = new URLSearchParams()
    for (const name of ['q', ...fields]) {
      const value = form.elements[name].value.trim()
      if (value) query.set(name, value)
    }
    history.replaceState(null, '', query.size ? `?${query}` : location.pathname)
  }

  const loadFromAddress = () => {
    const query = new URLSearchParams(location.search)
    form.elements.q.value = query.get('q') ?? ''
    for (const field of fields) {
      form.elements[field].value = query.get(field) ?? ''
      // An unknown value in the address leaves nothing selected.
      if (form.elements[field].selectedIndex < 0) form.elements[field].value = ''
    }
    apply()
  }

  form.addEventListener('input', () => {
    apply()
    saveToAddress()
  })
  form.addEventListener('submit', (event) => event.preventDefault())
  // Browsers can refill form fields after the script runs, so set them again.
  window.addEventListener('pageshow', loadFromAddress)

  form.hidden = false
  loadFromAddress()
})()
