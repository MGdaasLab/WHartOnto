import { describe, expect, it } from 'vitest';
import { render } from '@testing-library/react';
import { BrandMark } from './BrandMark';

describe('BrandMark', () => {
  it('gives every instance its own gradient ids so multiple marks do not collide', () => {
    const { container } = render(
      <>
        <BrandMark className="mark-a" />
        <BrandMark className="mark-b" />
      </>
    );
    const svgs = Array.from(container.querySelectorAll('svg'));
    expect(svgs).toHaveLength(2);

    const gradientIds = svgs.map((svg) => Array.from(svg.querySelectorAll('linearGradient')).map((node) => node.id));
    expect(gradientIds[0]).toHaveLength(4);
    expect(gradientIds[1]).toHaveLength(4);
    gradientIds[0].forEach((id) => expect(gradientIds[1]).not.toContain(id));

    // 每个 path 都必须引用本实例自己的渐变,否则第二个实例会串色
    svgs.forEach((svg, index) => {
      const ownIds = gradientIds[index];
      Array.from(svg.querySelectorAll('path')).forEach((path) => {
        const reference = /url\(#([^)]+)\)/.exec(path.getAttribute('fill') ?? '')?.[1];
        expect(reference).toBeTruthy();
        expect(ownIds).toContain(reference);
      });
    });
  });

  it('is decorative by default and labelled when a title is provided', () => {
    const decorative = render(<BrandMark />);
    expect(decorative.container.querySelector('svg')).toHaveAttribute('aria-hidden', 'true');
    decorative.unmount();

    const labelled = render(<BrandMark title="WHartOnto" />);
    expect(labelled.getByRole('img', { name: 'WHartOnto' })).toBeInTheDocument();
  });
});
