import { useEffect, useMemo, useState } from 'react';
import { api } from '../../api/client';
import type { OntologyObjectType, OntologyProperty } from '../../api/types';

/** 一次拉取指定对象类型列表的属性清单，供条件摘要与成员权限矩阵复用。 */
export function usePropertiesByTypeId(projectId: string | undefined, typeIds: string[], enabled: boolean) {
  const typeIdsKey = typeIds.join(',');
  const fakeTypes = useMemo(
    () => (typeIdsKey ? typeIdsKey.split(',').map((id) => ({ id }) as OntologyObjectType) : []),
    [typeIdsKey]
  );
  return useAllProperties(projectId, fakeTypes, enabled);
}

export function useAllProperties(projectId: string | undefined, objectTypes: OntologyObjectType[], enabled: boolean) {
  const [state, setState] = useState<{ byType: Record<string, OntologyProperty[]>; loaded: boolean }>({
    byType: {},
    loaded: false
  });
  const typeKey = objectTypes.map((type) => type.id).join(',');

  useEffect(() => {
    if (!projectId || !enabled) return;
    if (!typeKey) {
      setState({ byType: {}, loaded: true });
      return;
    }
    let cancelled = false;
    setState((prev) => ({ ...prev, loaded: false }));
    Promise.all(
      typeKey.split(',').map((typeId) =>
        api.properties(projectId, typeId)
          .then((rows) => [typeId, rows] as const)
          .catch(() => [typeId, []] as const)
      )
    ).then((entries) => {
      if (!cancelled) setState({ byType: Object.fromEntries(entries), loaded: true });
    });
    return () => {
      cancelled = true;
    };
  }, [projectId, enabled, typeKey]);

  return state;
}
