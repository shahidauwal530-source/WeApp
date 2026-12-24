const HAUSA_BAD_WORDS = [
  'dan iska',
  'yar iska',
  'shege',
  'shegiya',
  'karuwa',
  'ubanka',
  'uwarka',
  'tsinanne',
  'tsinanniya',
  'bura',
  'gindi',
  'kaciya',
  'mahaukaci',
  'jahili',
  'kafiri',
  'munafuki'
];

const ENGLISH_BAD_WORDS = [
  'fuck',
  'fucking',
  'shit',
  'bitch',
  'asshole',
  'bastard',
  'motherfucker',
  'dick',
  'pussy',
  'slut',
  'whore',
  'nigger',
  'faggot',
  'retard',
  'kill yourself',
  'kys'
];

const ALL_BAD_WORDS = [...HAUSA_BAD_WORDS, ...ENGLISH_BAD_WORDS];

function escapeRegExp(s) {
  return s.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
}

const BAD_WORD_PATTERNS = ALL_BAD_WORDS.map((term) => ({
  term,
  regex: new RegExp(`\\b${escapeRegExp(term)}\\b`, 'i')
}));

function detectBadLanguage(text) {
  const clean = String(text || '').toLowerCase();
  if (!clean.trim()) return { flagged: false, matchedTerms: [] };
  const matchedTerms = [];
  for (const entry of BAD_WORD_PATTERNS) {
    if (entry.regex.test(clean)) {
      matchedTerms.push(entry.term);
    }
  }
  return {
    flagged: matchedTerms.length > 0,
    matchedTerms
  };
}

function normalizePostPrivacy(raw) {
  const val = String(raw || '').trim().toLowerCase();
  if (val === 'friends of friends' || val === 'fof') return 'Friends of Friends';
  if (val === 'friends only' || val === 'friends') return 'Friends Only';
  if (val === 'only me' || val === 'private') return 'Only Me';
  return 'Public';
}

module.exports = {
  HAUSA_BAD_WORDS,
  ENGLISH_BAD_WORDS,
  detectBadLanguage,
  normalizePostPrivacy
};
