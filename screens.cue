package parallax

import "strings"

_names: ["routes", "cost", "target"]
_labels: {
	AGREES:    "Agrees"
	QUALIFIES: "Adds context"
	DISAGREES: "Differs"
	NOT_FOUND: "No matching passage"
	UNCLEAR:   "Unclear"
}
_buttons: [for i, name in _names {
	"<button type=\"button\" data-on-click=\"selectClaim\" aria-pressed=\"{\(name)}\" id=\"\(name)\">\(edition.claims[i].text)</button>"
}]
_explanations: [for i, name in _names {
    "<p class=\"explanation \(name)\">\(edition.claims[i].explanation)</p>"
}]
_panels: [for i, name in _names {
	let claim = edition.claims[i]
	let rows = [for j, paper in edition.outlets {
		let quote = [if claim.passages[j] != null {claim.passages[j]}, "No estimate appears in the reviewed text."][0]
		"<article><h3>\(paper)</h3><strong>\(_labels[claim.relations[j]])</strong><p>\(quote)</p></article>"
	}]
	"<div class=\"sources \(name)\">\(strings.Join(rows, ""))</div>"
}]
code: surface: screens: reader: markup: """
	<section class="screen" data-screen="reader">
	  <div class="edition" data-live="selection" data-filter="id=eq.current" data-project='{"routes":{"eq":["claim","routes"]},"cost":{"eq":["claim","cost"]},"target":{"eq":["claim","target"]}}'>
	    <template data-item>
	      <div class="spread showing-{claim}">
	        <div class="lead">
	          <p class="meta">\(edition.publisher) · Fictional example</p>
	          <h2>\(edition.title)</h2>
	          <p>Select a sentence to compare coverage.</p>
	          \(strings.Join(_buttons, ""))
	          <details id="explain"><summary>Explain this passage</summary>\(strings.Join(_explanations, ""))</details>
	          <details id="entity"><summary>Who is \(edition.agency)?</summary><p>Organization · The bus operator in the original report. Bay Daily also names \(edition.agency) in its reporting.</p></details>
	          <details id="additional"><summary>What am I missing?</summary><p>Additional detail from \(edition.outlets[edition.additional.source]) beyond the reviewed article.</p><p>“\(edition.additional.text)”</p></details>
	          <details id="restricted"><summary>Example with a subscription link</summary><p>Original body unavailable. Accessible coverage from \(edition.outlets[1])</p><p>“\(edition.claims[0].passages[1])”</p></details>
	        </div>
	        <div class="coverage" aria-live="polite">
	          <h2>How other sources put it</h2>
	          \(strings.Join(_panels, ""))
	        </div>
	      </div>
	    </template>
	  </div>
	</section>
	"""
