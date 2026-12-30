// The response shapes validated against tasks.json before use.
export type Replies = {
  answer: { points: Array<{ text: string; refs: Array<string> }>; missing: string; query: string };
  comments: {
    question: string;
    positions: Array<{
      key: number;
      existing: number;
      name: string;
      summary: string;
      comments: Array<number>;
      example: number;
      event: number;
    }>;
  };
  extend: { pages: Array<{ url: string; title: string; official: boolean }> };
  group: {
    offTopic: Array<number>;
    headline: string;
    summary: string;
    summaryRefs: Array<string>;
    events: Array<{
      existing: number;
      date: string;
      end: string;
      stated: boolean;
      planned: boolean;
      title: string;
      text: string;
      refs: Array<string>;
    }>;
    conflicts: Array<{
      about: string;
      first: string;
      firstRef: string;
      second: string;
      secondRef: string;
      note: string;
    }>;
  };
  links: { items: Array<{ item: number; links: Array<number>; official: Array<number> }> };
  name: {
    name: string;
    language: string;
    searchLanguage: string;
    country: string;
    queries: Array<string>;
    names: Array<string>;
    discussion: string;
  };
  positions: {
    question: string;
    positions: Array<{ key: number; existing: number; name: string; summary: string }>;
    sayings: Array<{ position: number; ref: string; speaker: string; event: number }>;
    agreed: Array<{ text: string; refs: Array<string> }>;
    open: Array<{ text: string; refs: Array<string> }>;
  };
  quotes: {
    items: Array<{
      item: number;
      states: Array<number>;
      dates: Array<number>;
      passing: Array<number>;
      query: string;
    }>;
  };
  relate: {
    currentOffTopic: boolean;
    offTopic: number[];
    headlineRefs: string[];
    events: Array<{
      event: number;
      relevance: "direct" | "context" | "unrelated";
      text: string;
      refs: string[];
    }>;
  };
};
