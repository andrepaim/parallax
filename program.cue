@extern(embed)
package parallax

import pronto "github.com/bonisoft3/pronto"

_designMd: _ @embed(file="DESIGN.md", type=text)
_edition:  _ @embed(file="reader/edition.json")
edition: _edition & {
	publisher: string
	title:     string
	summary:   string
	agency: string
	additional: {source: 1, text: string}
	outlets:   [string, string, string]
	claims:    [#Claim, #Claim, #Claim]
}
#Claim: {
	explanation: string
	text:      string
	passages:  [string, string | null, string]
	relations: [#Tag, #Tag, #Tag]
}
#Tag: "AGREES" | "QUALIFIES" | "DISAGREES" | "NOT_FOUND" | "UNCLEAR"
code: pronto.#App & {
	state: entities: {
		Selection: {
			id: "0xae6951f629ab9f4a"
			table:      "selection"
			durability: "tab"
			fields: [
				{ordinal: 1, name: "id", type: "string", pk: true, cel: "this == 'current'"},
				{ordinal: 2, name: "claim", type: "string", cel: "this in ['routes', 'cost', 'target']"},
			]
			seed: [{id: "current", claim: "routes"}]
		}
	}
	capabilities: {blobs: false, hatches: {}, vendored: {}}
	surface: {
		screens: reader: {
			title:  "Reader"
			route:  "/"
			states: ["populated"]
			paths: compare: {states: ["populated", "populated"], accepts: ["accept-compare", "accept-context"]}
		}
		handlers: {}
		flows:    {}
		design:   (pronto.#DesignMd & {text: _designMd}).design
	}
	meta: {
		name:        "parallax"
		description: "Compare each claim with the passages it came from."
		ir: sha256: "0421ac586143138d9642443d774678e6b085c858b0279418af6d0e601c248a0d"
		targets:   ["pages"]
		decisions: {"decision-escape-hatches": {}}
		tests: "test-context": {
            of: "reader"
            says: "The reader walk checks contextual help and attribution"
            given: {claim: "cost"}
            when: "Open the explanation, agency, additional detail and restricted example"
            then: "output.explanation.contains('spending ceiling') && output.agency.contains('Harbor Transit') && output.additional.contains('monthly passenger counts') && output.restricted.contains('Bay Daily')"
        }
        tests: "test-compare": {
            of: "reader"
            says: "Claim selection changes the visible passages in tests/walk.cjs"
            given: {claim: "routes"}
            when: "Select cost, target, then routes"
            then: "output.cost.contains('spend up to') && output.target.contains('No matching passage') && output.routes.contains('Express buses are excluded')"
        }
	}
}
cluster:  (pronto.#DefaultCluster & {"code": code, statics: terminal.surface.statics}).out
terminal: (pronto.#DefaultTerminal & {"code": code}).out
loop:     (pronto.#DefaultLoop & {"code": code, "cluster": cluster, "terminal": terminal}).out
loop: surface: checks:   _testSuites.checks
build: project: targets: _testSuites.targets
_testSuites: pronto.#TestSuites & {
	tests: unit: {
		files:  ["tests/reader.test.ts"]
		srcs:   ["shell/handlers/**", "reader/**", "android/app/src/main/assets/edition.json"]
		seeded: false
		do:     "deno test --no-config --no-lock --allow-read tests/reader.test.ts"
		note:   "Checks sentence selection and the evidence shared with the native reader"
	}
}
build: (pronto.#DefaultBuild & {"code": code, "loop": loop, "cluster": cluster, "terminal": terminal}).out
out:   pronto.#emit & {"code": code, "cluster": cluster, "terminal": terminal, "loop": loop, "build": build}
