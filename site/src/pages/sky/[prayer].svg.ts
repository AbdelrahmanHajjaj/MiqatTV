// The app's own Home sky for each prayer, drawn by the shared artwork module.
import { stillwaterSvg } from '../../../../shared/design/background-art.mjs';
import tokens from '../../../../shared/design/mihrab/tokens.json';
import { DAY } from '../../lib/day';

const color = tokens.color as Record<string, { $value: string }>;
const palette = Object.fromEntries(['lapis-950', 'lapis-900', 'gold-400'].map(name => [name, color[name].$value]));

export const getStaticPaths = () => DAY.map(({ id, index }) => ({ params: { prayer: id }, props: { index } }));

export const GET = ({ props }: { props: { index: number } }) =>
  new Response(stillwaterSvg(palette, props.index), { headers: { 'Content-Type': 'image/svg+xml' } });
