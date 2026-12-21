import { useId } from 'react';

/**
 * WHartOnto 品牌标识（渐变 W 形环）。
 *
 * 直接用内联 SVG 而不是 <img>：这样能跟随容器尺寸缩放、在深色/浅色底上都能用，
 * 也避免额外一次静态资源请求。渐变 id 用 useId 派生，同页多实例不会互相覆盖。
 */
export function BrandMark({ className, title }: { className?: string; title?: string }) {
  const rawId = useId();
  const uid = rawId.replace(/[^a-zA-Z0-9_-]/g, '');
  const blue = `wo-blue-${uid}`;
  const cyan = `wo-cyan-${uid}`;
  const green = `wo-green-${uid}`;
  const greenTop = `wo-green-top-${uid}`;

  return (
    <svg
      className={className}
      viewBox="0 0 185.64 166.51"
      role={title ? 'img' : undefined}
      aria-hidden={title ? undefined : true}
      aria-label={title}
      focusable="false"
    >
      {title && <title>{title}</title>}
      <defs>
        <linearGradient id={blue} x1="61.68" y1="155.36" x2="62.19" y2="5.2" gradientUnits="userSpaceOnUse">
          <stop offset=".12" stopColor="#0080f7" />
          <stop offset=".57" stopColor="#01acfe" />
          <stop offset=".99" stopColor="#00a1fa" />
        </linearGradient>
        <linearGradient id={cyan} x1="49.31" y1="85.71" x2="214.25" y2="133.35" gradientUnits="userSpaceOnUse">
          <stop offset="0" stopColor="#0256bb" />
          <stop offset=".32" stopColor="#0198e5" />
          <stop offset=".6" stopColor="#0fc9e1" />
        </linearGradient>
        <linearGradient id={green} x1="152.09" y1="159.3" x2="140.02" y2="76.06" gradientUnits="userSpaceOnUse">
          <stop offset="0" stopColor="#05b1bb" />
          <stop offset=".57" stopColor="#0fcf74" />
          <stop offset=".99" stopColor="#2bd562" />
        </linearGradient>
        <linearGradient id={greenTop} x1="60.5" y1="32.13" x2="173.3" y2="32.13" gradientUnits="userSpaceOnUse">
          <stop offset="0" stopColor="#05b1bb" />
          <stop offset=".57" stopColor="#0fcf74" />
          <stop offset=".99" stopColor="#2bd562" />
        </linearGradient>
      </defs>
      <g>
        <path
          fill={`url(#${blue})`}
          d="M94.69,0c-19.62-.17-40.06,6.24-57.6,19.59C-1.84,49.25-11.71,101.78,15.06,136.94c24.44,32.1,70.97,38.59,108.52,16.91-23.9-.54-47.1-11.51-62.21-31.92-26.29-35.51-18.15-86.11,18.2-113.02"
        />
        <path
          fill={`url(#${cyan})`}
          d="M180.56,47.39s-60.1,52.49-111.82,83.13c-18.31,11.44-40.45,11.82-56.79,1.95.98,1.51,2,3,3.11,4.46,23.76,31.2,68.38,38.2,105.34,18.66,16.83-.71,28.02-8.03,28.02-8.03,32.89-25.05,45.08-66.44,32.13-100.17Z"
        />
        <path
          fill={`url(#${green})`}
          d="M180.55,47.4c-.23.2-13.38,11.67-32.59,26.96,10.42,29.11-.76,62.45-26.91,82.56-4.19,3.22-8.75,6.1-13.67,8.57-.29.15-.59.28-.89.42,8.77-1.49,17.49-4.27,25.86-8.4,5.55-2.74,10.94-6.04,16.08-9.95,32.89-25.04,45.07-66.43,32.12-100.16Z"
        />
        <path
          fill={`url(#${greenTop})`}
          d="M143.19,63.94l30.11-30.68c-.95-1.45-1.94-2.88-3-4.28-8.28-10.88-19.05-18.86-31.13-23.86-17.01-7.04-36.38-6.45-52.53,2.39-3.17,1.74-6.25,3.73-9.2,5.98-6.82,5.2-12.46,11.39-16.93,18.23,32.72-8.34,66.8,4.26,82.69,32.22Z"
        />
      </g>
    </svg>
  );
}
