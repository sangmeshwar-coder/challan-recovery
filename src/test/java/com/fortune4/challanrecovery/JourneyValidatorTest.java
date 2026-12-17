package com.fortune4.challanrecovery;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.fortune4.challanrecovery.campaign.journey.dto.JourneyDef;
import com.fortune4.challanrecovery.campaign.journey.dto.NodeDef;
import com.fortune4.challanrecovery.campaign.journey.service.DefaultJourney;
import com.fortune4.challanrecovery.campaign.journey.service.JourneyValidator;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

class JourneyValidatorTest {

	@Test
	void defaultJourneyIsValid() {
		assertThat(JourneyValidator.validate(DefaultJourney.build())).isEmpty();
	}

	@Test
	void defaultJourneySurvivesJsonRoundTrip() {
		ObjectMapper mapper = JsonMapper.builder().build();
		JourneyDef original = DefaultJourney.build();
		JourneyDef copy = mapper.readValue(mapper.writeValueAsString(original), JourneyDef.class);
		assertThat(copy).isEqualTo(original);
		assertThat(JourneyValidator.validate(copy)).isEmpty();
	}

	@Test
	void missingTargetIsReported() {
		JourneyDef d = DefaultJourney.build();
		List<NodeDef> nodes = new ArrayList<>(d.nodes());
		nodes.removeIf(n -> n.id().equals("n_exit_stop"));
		JourneyDef broken = new JourneyDef(d.version(), d.maxCycles(), d.cycleGapDays(), d.start(), nodes);
		assertThat(JourneyValidator.validate(broken)).anyMatch(e -> e.message().contains("does not exist"));
	}

	@Test
	void maxCyclesOutOfRangeIsReported() {
		JourneyDef d = DefaultJourney.build();
		JourneyDef broken = new JourneyDef(d.version(), 0, d.cycleGapDays(), d.start(), d.nodes());
		assertThat(JourneyValidator.validate(broken)).anyMatch(e -> e.message().contains("Max cycles"));
	}
}
