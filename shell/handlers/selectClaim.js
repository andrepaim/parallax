({context, event}) => {
  const row = (context.items ?? [])[0];
  const claim = event.from;
  if (!row || event.type !== "click" || row.claim === claim ||
      (claim !== "routes" && claim !== "cost" && claim !== "target")) return {updates: []};
  return {updates: [{op: "patch", id: row.id, row: {claim}}]};
}
