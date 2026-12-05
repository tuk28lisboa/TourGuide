/*
 * Minimal ID3v2.3 / v2.4 reader: extracts the title (TIT2) and front-cover picture (APIC)
 * from an mp3 Blob, so the admin tool can preview what the tablet will show.
 */
(function (root) {
  'use strict';

  function syncsafe(b, o) {
    return ((b[o] & 0x7f) << 21) | ((b[o + 1] & 0x7f) << 14) | ((b[o + 2] & 0x7f) << 7) | (b[o + 3] & 0x7f);
  }

  function be32(b, o) {
    return ((b[o] << 24) | (b[o + 1] << 16) | (b[o + 2] << 8) | b[o + 3]) >>> 0;
  }

  function decodeText(bytes, enc) {
    let label = 'windows-1252';
    if (enc === 1) {
      if (bytes[0] === 0xff && bytes[1] === 0xfe) { label = 'utf-16le'; bytes = bytes.subarray(2); }
      else if (bytes[0] === 0xfe && bytes[1] === 0xff) { label = 'utf-16be'; bytes = bytes.subarray(2); }
      else label = 'utf-16le';
    } else if (enc === 2) {
      label = 'utf-16be';
    } else if (enc === 3) {
      label = 'utf-8';
    }
    return new TextDecoder(label).decode(bytes).split('\0')[0];
  }

  // Index of the string terminator at or after `start`, or -1.
  function findTerminator(bytes, start, enc) {
    if (enc === 1 || enc === 2) {
      for (let i = start; i + 1 < bytes.length; i += 2) {
        if (bytes[i] === 0 && bytes[i + 1] === 0) return i;
      }
      return -1;
    }
    for (let i = start; i < bytes.length; i++) if (bytes[i] === 0) return i;
    return -1;
  }

  function deunsync(bytes) {
    const out = [];
    for (let i = 0; i < bytes.length; i++) {
      out.push(bytes[i]);
      if (bytes[i] === 0xff && bytes[i + 1] === 0x00) i++;
    }
    return Uint8Array.from(out);
  }

  async function readId3(blob) {
    const result = { title: null, artist: null, year: null, cover: null };
    const head = new Uint8Array(await blob.slice(0, 10).arrayBuffer());
    if (head.length < 10 || head[0] !== 0x49 || head[1] !== 0x44 || head[2] !== 0x33) return result; // "ID3"
    const major = head[3];
    const flags = head[5];
    if (major !== 3 && major !== 4) return result;

    const size = syncsafe(head, 6);
    let tag = new Uint8Array(await blob.slice(10, 10 + size).arrayBuffer());
    if (major === 3 && (flags & 0x80)) tag = deunsync(tag);

    let pos = 0;
    if (flags & 0x40) pos = major === 4 ? syncsafe(tag, 0) : be32(tag, 0) + 4; // skip extended header

    let coverType = -1;
    while (pos + 10 <= tag.length) {
      if (tag[pos] === 0) break; // padding
      const id = String.fromCharCode(tag[pos], tag[pos + 1], tag[pos + 2], tag[pos + 3]);
      const fsize = major === 4 ? syncsafe(tag, pos + 4) : be32(tag, pos + 4);
      const fflags = (tag[pos + 8] << 8) | tag[pos + 9];
      const start = pos + 10;
      const end = start + fsize;
      if (fsize <= 0 || end > tag.length) break;
      pos = end;

      const compressedOrEncrypted = major === 4 ? (fflags & 0x000c) : (fflags & 0x00c0);
      if (compressedOrEncrypted) continue;
      let data = tag.subarray(start, end);
      if (major === 4 && (fflags & 0x0001)) data = data.subarray(4); // data length indicator

      if (id === 'TIT2' && result.title == null && data.length > 1) {
        result.title = decodeText(data.subarray(1), data[0]).trim() || null;
      } else if ((id === 'TYER' || id === 'TDRC') && result.year == null && data.length > 1) {
        // v2.3 stores the year in TYER, v2.4 stores a (possibly full) date in TDRC: keep the year.
        const found = decodeText(data.subarray(1), data[0]).match(/\d{4}/);
        result.year = found && found[0] !== '0000' ? found[0] : null;
      } else if (id === 'TPE1' && result.artist == null && data.length > 1) {
        result.artist = decodeText(data.subarray(1), data[0]).trim() || null;
      } else if (id === 'APIC' && coverType !== 3 && data.length > 4) {
        const enc = data[0];
        const mimeEnd = findTerminator(data, 1, 0);
        if (mimeEnd < 0) continue;
        let mime = '';
        for (let i = 1; i < mimeEnd; i++) mime += String.fromCharCode(data[i]);
        const pictureType = data[mimeEnd + 1];
        const descStart = mimeEnd + 2;
        const descEnd = findTerminator(data, descStart, enc);
        if (descEnd < 0) continue;
        const imgStart = descEnd + (enc === 1 || enc === 2 ? 2 : 1);
        if (imgStart >= data.length) continue;
        if (coverType === -1 || pictureType === 3) {
          coverType = pictureType;
          result.cover = new Blob([data.slice(imgStart)], {
            type: mime.indexOf('/') > 0 ? mime : 'image/jpeg'
          });
        }
      }
    }
    return result;
  }

  if (typeof module !== 'undefined' && module.exports) module.exports = { readId3 };
  else root.readId3 = readId3;
})(typeof window !== 'undefined' ? window : globalThis);
