const choose = (0, eval)(await Deno.readTextFile("shell/handlers/selectClaim.js"));
Deno.test("claim changes are idempotent and scoped to the selection", () => {
  for (const claim of ["routes", "cost", "target"]) {
    for (const from of ["routes", "cost", "target", "bogus"]) {
      const res = choose({context:{items:[{id:"current",claim}]},event:{type:"click",from}});
      const expected = claim === from || from === "bogus" ? [] : [{op:"patch",id:"current",row:{claim:from}}];
      if (JSON.stringify(res.updates)!==JSON.stringify(expected)) throw Error(from);
    }
  }
});
Deno.test("shared evidence never presents missing text as a quotation", async () => {
  const edition = JSON.parse(await Deno.readTextFile("reader/edition.json"));
  for(const claim of edition.claims){
    for (const [j, tag] of claim.relations.entries()) {
      if ((tag==="NOT_FOUND") !== (claim.passages[j]===null)) throw Error(claim.text);
    }
  }
  if (!edition.claims[1].passages[2].includes("up to")) throw Error("Missing ceiling");
});
Deno.test("Android ships the same edition as the Pronto reader", async () => {
  const read = async (file: string) => JSON.stringify(JSON.parse(await Deno.readTextFile(file)),
    (_, value) => value && typeof value === "object" && !Array.isArray(value)
      ? Object.fromEntries(Object.entries(value).sort(([a], [b]) => a.localeCompare(b))) : value);
  if (await read("android/app/src/main/assets/edition.json") !== await read("reader/edition.json")) {
    throw Error("Re-export edition from CUE for Android");
  }
});
Deno.test("the agency is in both stories and the additional detail is separate", async () => {
  const {additional, agency, claims, outlets} = JSON.parse(await Deno.readTextFile("reader/edition.json"));
  if (!claims[0].text.includes(agency) || !additional.text.includes(agency)) throw Error("Missing name");
  if (outlets[additional.source] !== "Bay Daily" || JSON.stringify(claims).includes(additional.text))
    throw Error("Wrong additional detail");
  if (!claims[1].explanation.includes("ceiling")) throw Error("Wrong cost explanation");
});
