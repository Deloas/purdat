import { createApp } from 'vue'
import App from './App.vue'
import { router } from './router'
import { vReveal } from './directives/reveal'

import '@fontsource/ibm-plex-sans/400.css'
import '@fontsource/ibm-plex-sans/500.css'
import '@fontsource/ibm-plex-sans/600.css'
import '@fontsource/ibm-plex-mono/400.css'
import '@fontsource/ibm-plex-mono/500.css'
import '@fontsource/newsreader/400.css'
import '@fontsource/newsreader/500.css'
import '@fontsource/newsreader/400-italic.css'

import './styles/tokens.css'
import './styles/base.css'
import './styles/components.css'

createApp(App).use(router).directive('reveal', vReveal).mount('#app')
