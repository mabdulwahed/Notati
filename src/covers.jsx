// The drawn covers of notebooks. A notebook keeps the name of its cover in `cover`; one without gets a cover from its id,
// so each notebook looks the same on every device.
const ART = {
  dunes: <><rect width="110" height="135" fill="#f1c998" /><circle cx="38" cy="38" r="14" fill="#fff3da" /><path d="M0 82 30 56l22 16 26-28 32 34v57H0z" fill="#c47b4a" /><path d="M0 106q32-22 62-8t48-8v45H0z" fill="#8f4f2e" /></>,
  arcs: <><rect width="110" height="135" fill="#0c5f5b" /><g fill="none" stroke="#8fd3cc" strokeWidth="5"><circle cx="0" cy="135" r="28" /><circle cx="0" cy="135" r="50" /><circle cx="0" cy="135" r="72" /><circle cx="0" cy="135" r="94" /></g></>,
  circles: <><rect width="110" height="135" fill="#e9b9c4" /><circle cx="30" cy="100" r="40" fill="#b8506b" /><circle cx="78" cy="52" r="24" fill="#f8e6e4" /></>,
  leaves: <><rect width="110" height="135" fill="#f2d36b" /><g fill="#5c7a34"><ellipse cx="38" cy="50" rx="11" ry="26" transform="rotate(-32 38 50)" /><ellipse cx="66" cy="50" rx="11" ry="26" transform="rotate(32 66 50)" /><ellipse cx="34" cy="88" rx="11" ry="26" transform="rotate(-50 34 88)" /><ellipse cx="70" cy="88" rx="11" ry="26" transform="rotate(50 70 88)" /></g><path d="M52 24v96" stroke="#3f5723" strokeWidth="3" /></>,
  books: <><rect width="110" height="135" fill="#33406e" /><g fill="#c9d2f2"><rect x="20" y="42" width="13" height="66" /><rect x="37" y="30" width="10" height="78" fill="#e59a5b" /><rect x="51" y="50" width="16" height="58" /><rect x="71" y="38" width="11" height="70" fill="#8fa2de" /></g><path d="M12 108h80" stroke="#fff" strokeWidth="3" /></>,
  dawn: <><rect width="110" height="135" fill="#cdbdeb" /><path d="M0 0h110L0 135z" fill="#7a5bb8" /><circle cx="52" cy="66" r="20" fill="#fbe7a0" /></>,
  waves: <><rect width="110" height="135" fill="#bfe0f2" /><path d="M0 52q27-20 55 0t55 0v83H0z" fill="#5aa3cf" /><path d="M0 82q27-20 55 0t55 0v53H0z" fill="#2b6f9f" /><path d="M0 110q27-18 55 0t55 0v25H0z" fill="#174a70" /></>,
  night: <><rect width="110" height="135" fill="#1f2937" /><circle cx="60" cy="50" r="22" fill="#f4e3b2" /><circle cx="70" cy="43" r="19" fill="#1f2937" /><g fill="#f4e3b2"><circle cx="22" cy="28" r="2.5" /><circle cx="86" cy="84" r="2.5" /><circle cx="30" cy="76" r="2" /><circle cx="18" cy="54" r="1.6" /></g><path d="M0 112 34 92l28 14 48-24v53H0z" fill="#3f5168" /></>,
  tiles: <><rect width="110" height="135" fill="#e7ddcc" /><g fill="#a4553a"><path d="M27 13 47 33 27 53 7 33z" /><path d="M75 53 95 73 75 93 55 73z" /><path d="M27 93l20 20-20 20-20-20z" /></g><g fill="#2f6f6a"><path d="M75 13 95 33 75 53 55 33z" /><path d="M27 53 47 73 27 93 7 73z" /><path d="M75 93l20 20-20 20-20-20z" /></g></>,
  stripes: <><rect width="110" height="135" fill="#f3efe6" /><path d="M0 30h110v14H0z" fill="#d9660f" /><path d="M0 52h110v8H0z" fill="#e8b04a" /><path d="M0 68h110v24H0z" fill="#25683f" /></>,
}

export const COVERS = Object.keys(ART)
const fromId = (id) => COVERS[[...id].reduce((sum, c) => (sum * 31 + c.charCodeAt(0)) >>> 0, 0) % COVERS.length]
export const folderCover = (f) => (ART[f.cover] ? f.cover : fromId(f.id))

export function Cover({ name, width }) {
  return (
    <span className="cover" style={{ width, height: Math.round((width * 135) / 110) }} aria-hidden="true">
      <svg viewBox="0 0 110 135" preserveAspectRatio="none">{ART[name]}</svg>
    </span>
  )
}
