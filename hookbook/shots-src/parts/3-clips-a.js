/* ------------------------------------------------------------------ */
/* Viral clips, rebuilt beat by beat from the Stars notes in Hookbook. */
/* Reconstructed: the real edits may differ. Sponsored posts left out. */
/* Beat: [label, shot, secs, say, on screen]                           */
/* ------------------------------------------------------------------ */
const CLIPS = [];
const clip = (id, acc, vid, views, saves, title, why, beats) =>
  CLIPS.push({ id, acc, vid, views, saves, title, why, beats: beats.map(([label, shot, secs, say, screen]) => ({ label, shot, secs, say, screen })) });

clip('krystal-lily-rescue', 'krystal', '7126554872094231850', 20600000, 65462, 'Clearance plant rescue',
  'A rescue arc from a sad cheap plant to a fresh start, with a real reveal. Each step teaches something, so it got 65K saves.', [
  ['Hook', 'push', 3, 'Only one thing that she needs…', 'The [store|Lowes] clearance was calling my name…'],
  ['Problem', 'hands', 6, 'Let\'s get her out of this pot. Look at that root ball.', 'Root bound 😬'],
  ['Fix 1', 'hands', 6, 'We break it up and rinse the old soil off the roots.', 'Rinse the roots'],
  ['Fix 2', 'pour', 5, 'Deeper pot, fresh [mix|soil], and a good drink.', 'Fresh start'],
  ['Aside', 'talk', 4, 'Don\'t look. This part is not cute.', 'Don\'t look 🙈'],
  ['Reveal', 'reveal', 5, 'And here is her new look.', 'The new look ✨'],
  ['CTA', 'raise', 3, 'It\'ll look worse before it gets better.', 'Worse before better'],
]);

clip('krystal-aloe-rescue', 'krystal', '7071676508812610859', 16300000, 43460, 'The $3 rescue',
  'A price in the first line plus a rescue promise. Viewers stay to see if a cheap plant survives.', [
  ['Hook', 'raise', 3, 'I got this [plant|aloe] for [price|$3]! We\'re gonna rescue it.', '[price|$3] [plant|aloe] rescue'],
  ['Problem', 'push', 5, '[problem|Two pots stacked, and the soil is soaking wet.]', 'Found the problem'],
  ['Fix 1', 'hands', 6, 'Off come the rotten bits. [joke|Like removing a bra.]', ''],
  ['Fix 2', 'hands', 6, 'Terracotta, [mix|cactus mix] and a bit of [extra|orchid bark].', 'Terracotta + gritty mix'],
  ['Bonus', 'overhead', 5, 'And it had [bonus|pups]! We split them off.', 'Free [bonus|pups] 🌱'],
  ['Rules', 'talk', 6, 'Bright indirect light. Water when [sign|the leaves get squishy].', 'Water when [sign|leaves get squishy]'],
  ['CTA', 'wide', 3, 'Bye!', ''],
]);

clip('krystal-water-myth', 'krystal', '7269534593181633834', 13600000, 36141, 'Text-only watering myth',
  '13 seconds, no voice, 13.6M views. It busts a common myth with a cheeky punchline that people send to friends.', [
  ['Hook', 'pour', 4, '', 'When we say water your [plant|cactus], this is not what we mean…'],
  ['Right way', 'overhead', 6, '', '[punch|Drown that hoe] (just on watering day though)'],
  ['End', 'push', 3, '', 'Full tip in the caption 👇'],
]);

clip('krystal-orchid-rebloom', 'krystal', '7606007698919853342', 9300000, 117309, 'Near-dead to rebloom (condensed)',
  'The most saved video here. Every cut is a rule worth keeping, and the months-later payoff rewards watching to the end.', [
  ['Hook', 'push', 4, 'If there is green, there is something to save.', 'We leave no [plant|orchids] behind here'],
  ['Find', 'wide', 4, 'Straight from the store\'s rescue shelf.', 'Rescue shelf find'],
  ['Soak', 'pour', 5, 'First, a long soak.', ''],
  ['Trim', 'hands', 6, '[rule1|Thin and wrinkly or mushy? Cut.]', 'Mushy = cut ✂️'],
  ['Pot', 'hands', 5, '[mix|Bark] and a [pot|clear pot].', ''],
  ['Rule', 'talk', 5, '[rule|In bloom, no fertilizer. Not in bloom, fertilizer.]', '[rule|In bloom: no fertilizer]'],
  ['Update', 'reveal', 6, '[months|4] months later…', '[months|4] months later 🌸'],
  ['CTA', 'raise', 4, 'With a little patience, yours can [payoff|rebloom] too.', 'Yours can too'],
]);

clip('krystal-grow-my-own', 'krystal', '7083134420785384746', 6800000, 26609, 'Grow your own in four steps',
  'An easy, almost lazy method anyone can try tonight. Short steps, no explaining.', [
  ['Hook', 'talk', 4, 'These [thing|avocados] are not cheap, so I\'ll grow my own…', ''],
  ['Step 1', 'hands', 4, '[step1|Pop the seed out.]', '1. [step1|Seed out]'],
  ['Step 2', 'hands', 4, '[step2|Skin off.]', '2. [step2|Skin off]'],
  ['Step 3', 'overhead', 5, '[step3|Damp paper towel, into a bag.]', '3. [step3|Towel + bag]'],
  ['End', 'wide', 4, 'And forget about it.', '4. Forget about it'],
]);

clip('krystal-first-reaction', 'krystal', '7657943496375995679', 6300000, 23970, 'Raw first reaction',
  'The most comments of her top 15. A real reaction plus a feeling people want to argue about.', [
  ['Hook', 'push', 3, 'She looking a little hungry.', 'I can\'t talk right now, I\'m terrified by what my [plant|flytrap] does!'],
  ['Setup', 'hands', 5, 'New [plant|flytrap]. Time for her [moment|first meal].', ''],
  ['Moment', 'push', 4, '[reaction|(screams) It snapped!]', '😱'],
  ['Question', 'talk', 5, '[question|Why do I feel bad?]', '[question|Why do I feel bad?]'],
  ['CTA', 'raise', 3, 'Welcome to the family.', 'Welcome to the family'],
]);

clip('krystal-months-later', 'krystal', '7202628907462429998', 6100000, 17048, 'Same rescue, months later',
  'Two hits from one rescue: post the rescue, then post it again months later with the result.', [
  ['Hook', 'push', 3, 'Only one thing that she needs…', ''],
  ['Recap', 'hands', 8, 'Quick recap: clearance [plant|lily], roots rinsed, new pot.', 'Day 1'],
  ['Turn', 'reveal', 4, '', '[months|7] months later…'],
  ['Payoff', 'pan', 5, 'And this is her [months|7] months later.', '[months|7] months later ✨'],
  ['CTA', 'talk', 4, 'Care questions? It\'s all in the caption.', 'Care tips in the caption'],
]);
