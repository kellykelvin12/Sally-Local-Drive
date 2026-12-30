(() => {
  const hues = {Blue:217, Teal:174, Green:137, Violet:264, Rose:340, Orange:22}
  const system = matchMedia('(prefers-color-scheme: dark)')
  let theme = 'System', accent = 'Blue'
  try {
    theme = localStorage.getItem('sally.theme') || theme
    accent = localStorage.getItem('sally.accent') || accent
  } catch {}
  function apply() {
    const root = document.documentElement
    root.toggleAttribute('data-dark',theme === 'Dark' || (theme === 'System' && system.matches))
    root.style.setProperty('--h',hues[accent] || 217)
  }
  apply()
  system.addEventListener('change',apply)
  document.addEventListener('DOMContentLoaded',() => {
    const mode = document.querySelector('#theme'), color = document.querySelector('#accent')
    mode.value = theme
    color.value = accent
    mode.onchange = color.onchange = () => {
      theme = mode.value
      accent = color.value
      apply()
      try {
        localStorage.setItem('sally.theme',theme)
        localStorage.setItem('sally.accent',accent)
      } catch {}
    }
  })
})()
