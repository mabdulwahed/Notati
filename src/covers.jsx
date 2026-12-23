// The covers of notebooks. A notebook keeps the name of its drawn cover in `cover`; one without gets a cover from its id,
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
  peaks: <><rect width="110" height="135" fill="#cfe3ea" /><circle cx="82" cy="32" r="12" fill="#fff" /><path d="M0 100 38 44l24 34 16-20 32 44v33H0z" fill="#54788c" /><path d="M38 44 24 64l9-3 6 7 7-8 6 4z" fill="#fff" /><path d="M0 112q50-22 110 0v23H0z" fill="#2c4a5a" /></>,
  palm: <><rect width="110" height="135" fill="#f6b26b" /><circle cx="60" cy="58" r="30" fill="#f9dfa6" /><path d="M56 128q-4-44 4-72" fill="none" stroke="#4a2f1d" strokeWidth="5" /><g fill="none" stroke="#2c5b3a" strokeWidth="6" strokeLinecap="round"><path d="M60 56Q42 40 26 54" /><path d="M60 56q-6-22-24-24" /><path d="M60 56q2-24 20-28" /><path d="M60 56q20-14 32 2" /><path d="M60 56q18 0 24 18" /><path d="M60 56Q42 56 36 74" /></g><path d="M0 122h110v13H0z" fill="#b5713a" /></>,
  city: <><rect width="110" height="135" fill="#2b2f5c" /><circle cx="84" cy="28" r="9" fill="#f4e3b2" /><path d="M0 78h18V58h20v26h12V40h22v34h14V62h24v73H0z" fill="#55599b" /><path d="M0 104h26V88h18v20h20V94h22v14h24v27H0z" fill="#171a3a" /><path d="M56 48h4v5h-4zM64 48h4v5h-4zM56 60h4v5h-4zM24 66h4v5h-4zM92 72h4v5h-4zM32 94h4v5h-4zM72 100h4v5h-4z" fill="#ffd27a" /></>,
  coffee: <><rect width="110" height="135" fill="#ead9c4" /><path d="M26 62h50v24a22 22 0 0 1-22 22h-6a22 22 0 0 1-22-22z" fill="#7a4a2b" /><path d="M76 68h6a10 10 0 0 1 0 20h-6" fill="none" stroke="#7a4a2b" strokeWidth="6" /><path d="M18 114h66" stroke="#4b2c18" strokeWidth="5" strokeLinecap="round" /><path d="M42 50q-7-8 0-16t0-14M60 50q-7-8 0-16t0-14" fill="none" stroke="#b08a66" strokeWidth="4" strokeLinecap="round" /></>,
  compass: <><rect width="110" height="135" fill="#1d4d57" /><circle cx="55" cy="68" r="36" fill="none" stroke="#e8d9b0" strokeWidth="4" /><path d="M55 40 64 68H46z" fill="#e4714a" /><path d="M55 96 46 68h18z" fill="#e8d9b0" /><path d="M55 22v8M55 106v8M9 68h8M93 68h8" stroke="#e8d9b0" strokeWidth="4" strokeLinecap="round" /></>,
  kites: <><rect width="110" height="135" fill="#8fd0e8" /><path d="M66 20 90 48 66 84 46 48z" fill="#e5533c" /><path d="M66 20v64M46 48h44" stroke="#8f2a1a" strokeWidth="2" /><path d="M66 84q-18 14-6 26t-14 20" fill="none" stroke="#fff" strokeWidth="3" /><path d="M24 78 36 92 24 110 14 92z" fill="#f6c945" /></>,
  petals: <><rect width="110" height="135" fill="#fbe4e6" /><g fill="#d95d7f"><ellipse cx="55" cy="38" rx="13" ry="20" /><ellipse cx="55" cy="38" rx="13" ry="20" transform="rotate(72 55 62)" /><ellipse cx="55" cy="38" rx="13" ry="20" transform="rotate(144 55 62)" /><ellipse cx="55" cy="38" rx="13" ry="20" transform="rotate(216 55 62)" /><ellipse cx="55" cy="38" rx="13" ry="20" transform="rotate(288 55 62)" /></g><circle cx="55" cy="62" r="10" fill="#f6c945" /><path d="M55 104v31" stroke="#4c7a45" strokeWidth="5" /></>,
  cactus: <><rect width="110" height="135" fill="#f4dcc0" /><g fill="none" stroke="#3f7d58" strokeWidth="14" strokeLinecap="round"><path d="M55 98V36" /><path d="M55 78H34V60" /><path d="M55 68h21V50" /></g><path d="M32 98h46l-6 30H38z" fill="#c0603b" /></>,
  rain: <><rect width="110" height="135" fill="#5b6f92" /><path d="M30 66a16 16 0 0 1 2-32 22 22 0 0 1 42-2 17 17 0 0 1 4 34z" fill="#e9eef7" /><path d="M36 80l-6 14M56 80l-6 14M76 80l-6 14M46 102l-6 14M66 102l-6 14" stroke="#a9c8f5" strokeWidth="4" strokeLinecap="round" /></>,
  planet: <><rect width="110" height="135" fill="#2a1f4d" /><circle cx="55" cy="66" r="25" fill="#ef8f6b" /><path d="M32 57q24 10 46 0M31 73q24 10 48 0" stroke="#c9623f" strokeWidth="4" fill="none" /><ellipse cx="55" cy="66" rx="44" ry="11" fill="none" stroke="#e9dcff" strokeWidth="3.5" transform="rotate(-20 55 66)" /><g fill="#fff"><circle cx="20" cy="24" r="2" /><circle cx="90" cy="112" r="2" /><circle cx="86" cy="22" r="1.6" /><circle cx="26" cy="112" r="1.6" /></g></>,
  lattice: <><rect width="110" height="135" fill="#14455c" /><g fill="none" stroke="#e0b65a" strokeWidth="3"><path d="M55 12 72 34l27 3-11 25 11 25-27 3-17 22-17-22-27-3 11-25L11 37l27-3z" /><path d="M55 34 65 48l17 2-7 16 7 16-17 2-10 14-10-14-17-2 7-16-7-16 17-2z" /></g><circle cx="55" cy="66" r="7" fill="#e0b65a" /><path d="M0 124h110" stroke="#e0b65a" strokeWidth="3" /></>,
  bricks: <><rect width="110" height="135" fill="#f0c9a8" /><g fill="#c65f45"><path d="M0 8h34v18H0zM40 8h40v18H40zM86 8h24v18H86z" /><path d="M0 58h34v18H0zM40 58h40v18H40zM86 58h24v18H86zM0 108h34v18H0zM40 108h40v18H40zM86 108h24v18H86z" /></g><g fill="#a5452f"><path d="M0 33h14v18H0zM20 33h40v18H20zM66 33h44v18H66zM0 83h14v18H0zM20 83h40v18H20zM66 83h44v18H66z" /></g></>,
  dots: <><rect width="110" height="135" fill="#ffd9d0" /><g fill="#f0735a"><circle cx="24" cy="22" r="8" /><circle cx="56" cy="22" r="8" /><circle cx="88" cy="22" r="8" /><circle cx="24" cy="82" r="8" /><circle cx="56" cy="82" r="8" /><circle cx="88" cy="82" r="8" /></g><g fill="#2f6f8f"><circle cx="40" cy="52" r="8" /><circle cx="72" cy="52" r="8" /><circle cx="40" cy="112" r="8" /><circle cx="72" cy="112" r="8" /></g></>,
  grid: <><rect width="110" height="135" fill="#f7f7f2" /><path d="M0 22h110M0 44h110M0 66h110M0 88h110M0 110h110M22 0v135M44 0v135M66 0v135M88 0v135" stroke="#b9cfe4" strokeWidth="2" /><path d="M22 88 44 66l22 11 22-42" fill="none" stroke="#2f7de1" strokeWidth="5" strokeLinecap="round" strokeLinejoin="round" /></>,
  teal: <><rect width="110" height="135" fill="#0f8f88" /><path d="M24 34h62v26H24z" fill="#fff" opacity=".92" /><path d="M34 47h42" stroke="#0f8f88" strokeWidth="4" strokeLinecap="round" /></>,
  wine: <><rect width="110" height="135" fill="#7d2440" /><path d="M24 34h62v26H24z" fill="#fff" opacity=".92" /><path d="M34 47h42" stroke="#7d2440" strokeWidth="4" strokeLinecap="round" /></>,
  navy: <><rect width="110" height="135" fill="#22406e" /><path d="M24 34h62v26H24z" fill="#fff" opacity=".92" /><path d="M34 47h42" stroke="#22406e" strokeWidth="4" strokeLinecap="round" /></>,
  charcoal: <><rect width="110" height="135" fill="#3a3f45" /><path d="M24 34h62v26H24z" fill="#fff" opacity=".92" /><path d="M34 47h42" stroke="#3a3f45" strokeWidth="4" strokeLinecap="round" /></>,
}

export const COVERS = Object.keys(ART)
const AUTO = COVERS.slice(0, 10) // stays as it is when covers are added, or notebooks would change theirs
const fromId = (id) => AUTO[[...id].reduce((sum, c) => (sum * 31 + c.charCodeAt(0)) >>> 0, 0) % AUTO.length]
const isPicture = (s) => /^data:image\/(jpeg|png|webp);base64,/.test(s || '')

// The name of a drawn cover, or the picture chosen from the device, which is kept in the notebook itself so that it syncs with it.
export const folderCover = (f) => (f.cover === 'image' && isPicture(f.coverImage) ? f.coverImage : ART[f.cover] ? f.cover : fromId(f.id))

export function Cover({ name, width }) {
  return (
    <span className="cover" style={{ '--w': `${width}px` }} aria-hidden="true">
      {isPicture(name) ? <img src={name} alt="" draggable="false" /> : <svg viewBox="0 0 110 135" preserveAspectRatio="none">{ART[name]}</svg>}
    </span>
  )
}

// A photo cut to the shape of a cover and made small, about 30 KB.
const SIZE = { width: 264, height: 324 }
export async function pictureCover(file) {
  const photo = await createImageBitmap(file)
  const scale = Math.max(SIZE.width / photo.width, SIZE.height / photo.height)
  const [w, h] = [photo.width * scale, photo.height * scale]
  const canvas = Object.assign(document.createElement('canvas'), SIZE)
  const ctx = canvas.getContext('2d')
  ctx.fillStyle = '#fff'
  ctx.fillRect(0, 0, SIZE.width, SIZE.height)
  ctx.imageSmoothingQuality = 'high'
  ctx.drawImage(photo, (SIZE.width - w) / 2, (SIZE.height - h) / 2, w, h)
  photo.close()
  return canvas.toDataURL('image/jpeg', 0.8)
}
