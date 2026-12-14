package com.neosoft.neoanalyzer.llm;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import org.springframework.stereotype.Service;

/** Map sur chaque lot (séquentiel), puis reduce sur la liste des résultats. */
@Service
public class MapReduce {

	public <M, R> R run(List<String> chunks, Function<String, M> map, Function<List<M>, R> reduce) {
		List<M> partials = new ArrayList<>();
		for (String chunk : chunks) {
			partials.add(map.apply(chunk));
		}
		return reduce.apply(partials);
	}
}
