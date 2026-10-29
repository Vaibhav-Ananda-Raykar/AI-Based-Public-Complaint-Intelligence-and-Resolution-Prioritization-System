package com.publiccomplaint.config;

import com.publiccomplaint.ai.AIAnalyzer;
import com.publiccomplaint.ai.AIException;
import com.publiccomplaint.ai.AIProvider;
import com.publiccomplaint.ai.AIResponseParser;
import com.publiccomplaint.ai.MockAIProvider;
import com.publiccomplaint.ai.OnlineAIProvider;
import com.publiccomplaint.priority.PriorityStrategy;
import com.publiccomplaint.priority.RuleBasedPriority;
import com.publiccomplaint.service.ComplaintManager;
import com.publiccomplaint.service.ComplaintValidator;
import com.publiccomplaint.service.DepartmentAssigner;
import com.publiccomplaint.service.SimilarityDetector;
import com.publiccomplaint.storage.ComplaintStore;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires the classic application modules (validator, AI, priority engine) as
 * Spring beans so the REST service reuses the exact, already-tested classes —
 * no duplicated logic.
 *
 * <p>AI provider selection (docs/05_AI_INTEGRATION.md): the online provider is
 * used when the {@code PUBLIC_COMPLAINT_AI_KEY} environment variable is set
 * (rule 15: keys come from the environment, never from source code);
 * otherwise the deterministic mock provider is used so the full workflow runs
 * without internet, key, or quota. The mock's output is test data and is
 * labeled as such in its own documentation.</p>
 */
@Configuration
public class LegacyModulesConfig {

    @Bean
    public ComplaintValidator complaintValidator() {
        return new ComplaintValidator();
    }

    @Bean
    public DepartmentAssigner departmentAssigner() {
        return new DepartmentAssigner();
    }

    @Bean
    public SimilarityDetector similarityDetector() {
        return new SimilarityDetector();
    }

    /**
     * The classic workflow coordinator, wired with the Spring beans above and
     * the MySQL-backed {@link ComplaintStore}. The REST layer and the classic
     * GUI share the exact same pipeline class.
     */
    @Bean
    public ComplaintManager complaintManager(ComplaintValidator validator,
                                             AIAnalyzer analyzer,
                                             DepartmentAssigner departmentAssigner,
                                             SimilarityDetector similarityDetector,
                                             PriorityStrategy priorityStrategy,
                                             ComplaintStore store) {
        return new ComplaintManager(validator, analyzer, departmentAssigner,
                similarityDetector, priorityStrategy, store);
    }

    @Bean
    public PriorityStrategy priorityStrategy() {
        return new RuleBasedPriority();
    }

    @Bean
    public AIProvider aiProvider() throws AIException {
        if (System.getenv(OnlineAIProvider.API_KEY_ENV_VAR) != null
                && !System.getenv(OnlineAIProvider.API_KEY_ENV_VAR).isBlank()) {
            return new OnlineAIProvider();
        }
        return new MockAIProvider();
    }

    @Bean
    public AIAnalyzer aiAnalyzer(AIProvider provider) {
        return new AIAnalyzer(provider, new AIResponseParser());
    }
}
