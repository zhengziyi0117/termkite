import Svg, { Circle, G, Path } from 'react-native-svg';
import { useMaterialPalette } from '../lib/materialPalette';

/** A small, theme-tinted stack of servers with a terminal on the top face. */
export function ServerArt() {
  const p = useMaterialPalette();
  return (
    <Svg width="100%" height="100%" viewBox="0 0 170 174" fill="none">
      <Path
        d="M8 112l72 39q6 3 12 0l70-38M12 82l68-37q6-3 12 0l64 35"
        stroke={p.middle}
        strokeDasharray="3 4"
        opacity={0.75}
      />
      <Path d="M17 87v18l26 14m105-48v34l-26 14M85 26V11" stroke={p.middle} strokeWidth={1.5} />
      <Path
        d="M25 119l54 29q6 3 12 0l54-29q7-4 0-8l-54-28q-6-3-12 0l-54 28q-7 4 0 8"
        fill={p.middle}
        opacity={0.22}
      />
      {[49, 25, 1].map((y, i) => (
        <G key={y} transform={`translate(0 ${y})`}>
          <Path d="M31 48v12q0 4 5 7l42 22q7 4 14 0l42-22q5-3 5-7V48Z" fill={p.deep} />
          <Path d="M31 48v12q0 4 5 7l42 22q3 2 7 2V62Z" fill={p.middle} />
          <Path
            d="M35 43l43-22q7-4 14 0l43 22q8 5 0 10L92 75q-7 4-14 0L35 53q-8-5 0-10"
            fill={i === 2 ? '#F7F6FF' : p.light}
            stroke="#FFF"
            strokeOpacity={0.72}
            strokeWidth={1.4}
          />
          <Path d="M43 63l12 6" stroke="#FFFFFF" strokeWidth={2.5} strokeLinecap="round" />
          <Circle cx={126} cy={64} r={2.4} fill="#8CFFCD" />
          <Circle cx={118} cy={68} r={2.4} fill={p.light} />
        </G>
      ))}
      <Path
        d="M64 46l14 7 14-7m-5 12 13-7"
        stroke={p.deep}
        strokeWidth={4}
        strokeLinecap="round"
        strokeLinejoin="round"
      />
      <Path
        d="M139 13q1 11 11 12-10 1-11 12-1-11-11-12 10-1 11-12M28 126q1 7 8 8-7 1-8 8-1-7-8-8 7-1 8-8"
        fill={p.primary}
      />
      {[
        [17, 85],
        [148, 70],
        [85, 10],
        [85, 153],
      ].map(([x, y]) => (
        <Circle key={y} cx={x} cy={y} r={4} fill={p.primary} stroke={p.container} strokeWidth={1.5} />
      ))}
    </Svg>
  );
}
