import { createRoot } from 'react-dom/client'
import { BrowserRouter, Link, Route, Routes } from 'react-router-dom'
import '@fontsource/barlow-condensed/latin-700.css'
import '@fontsource/barlow-condensed/latin-800.css'
import '@fontsource/dm-sans/latin-400.css'
import '@fontsource/dm-sans/latin-600.css'
import '@fontsource/dm-sans/latin-700.css'
import './styles.css'
import { Home } from './pages/Home'
import { CreateRoom, JoinRoom, Play } from './pages/EnterRoom'
import { RoomPage } from './pages/RoomPage'
import { Header } from './components/Shell'

createRoot(document.getElementById('root')!).render(<BrowserRouter><Routes>
  <Route path="/" element={<Home />} />
  <Route path="/play" element={<Play />} />
  <Route path="/create" element={<CreateRoom />} />
  <Route path="/join" element={<JoinRoom />} />
  <Route path="/room/:code" element={<RoomPage />} />
  <Route path="*" element={<><Header /><main className="content-width entry-page"><h1>Page not found</h1><Link to="/">Return home</Link></main></>} />
</Routes></BrowserRouter>)
