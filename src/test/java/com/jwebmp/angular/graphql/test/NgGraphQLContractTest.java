package com.jwebmp.angular.graphql.test;

import com.jwebmp.angular.graphql.INgGraphQLClient;
import com.jwebmp.angular.graphql.annotations.NgGraphQL;
import com.jwebmp.angular.graphql.annotations.NgGraphQLVariable;
import com.jwebmp.angular.graphql.annotations.NgGraphQLVariables;
import com.jwebmp.angular.graphql.implementations.AngularGraphQLScanModule;
import com.jwebmp.core.base.angular.client.annotations.angular.NgDataType;
import com.jwebmp.core.base.angular.client.annotations.references.NgImportReference;
import com.jwebmp.core.base.angular.client.annotations.typescript.TsDependency;
import com.jwebmp.core.base.angular.client.services.interfaces.INgDataType;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class NgGraphQLContractTest {

    @NgDataType
    static class Customer implements INgDataType<Customer> {}

    @NgGraphQL(operation = "query Plain { ping }")
    static class PlainQuery implements INgGraphQLClient<PlainQuery> {}

    @NgGraphQL(
            operation = "query Search($q: String) { search(q: $q) { id } } # `tick` and ${dollar} and \\ slash",
            responseType = Customer.class,
            responseArray = true,
            pollingEnabled = true,
            pollingIntervalMs = 5_000,
            fetchPolicy = NgGraphQL.FetchPolicy.NETWORK_ONLY,
            errorPolicy = NgGraphQL.ErrorPolicy.IGNORE)
    @NgGraphQLVariable(name = "o'brien", value = "'x'")
    @NgGraphQLVariable(name = "limit", value = "10")
    static class SearchQuery implements INgGraphQLClient<SearchQuery> {}

    @NgGraphQL(operation = "mutation Save { save }", operationType = NgGraphQL.OperationType.MUTATION, fetchOnCreate = true)
    static class SaveMutation implements INgGraphQLClient<SaveMutation> {}

    static class Unannotated implements INgGraphQLClient<Unannotated> {}

    private static String join(List<String> parts) {
        return String.join("\n", parts);
    }

    @Test
    void theAnnotationDefaultsDescribeASingletonCacheFirstQueryWithoutPolling() {
        NgGraphQL defaults = new PlainQuery().getAnnotation();

        assertEquals(NgGraphQL.OperationType.QUERY, defaults.operationType());
        assertTrue(defaults.singleton());
        assertFalse(defaults.fetchOnCreate());
        assertFalse(defaults.pollingEnabled());
        assertEquals(30_000, defaults.pollingIntervalMs());
        assertEquals(NgGraphQL.FetchPolicy.CACHE_FIRST, defaults.fetchPolicy());
        assertEquals(NgGraphQL.ErrorPolicy.NONE, defaults.errorPolicy());
        assertEquals(INgDataType.class, defaults.responseType());
        assertFalse(defaults.responseArray());
    }

    @Test
    void theEnumsMapToTheApolloClientPolicyStrings() {
        assertEquals("cache-first", NgGraphQL.FetchPolicy.CACHE_FIRST.policy());
        assertEquals("cache-and-network", NgGraphQL.FetchPolicy.CACHE_AND_NETWORK.policy());
        assertEquals("network-only", NgGraphQL.FetchPolicy.NETWORK_ONLY.policy());
        assertEquals("cache-only", NgGraphQL.FetchPolicy.CACHE_ONLY.policy());
        assertEquals("no-cache", NgGraphQL.FetchPolicy.NO_CACHE.policy());
        assertEquals("standby", NgGraphQL.FetchPolicy.STANDBY.policy());
        assertEquals("none", NgGraphQL.ErrorPolicy.NONE.policy());
        assertEquals("ignore", NgGraphQL.ErrorPolicy.IGNORE.policy());
        assertEquals("all", NgGraphQL.ErrorPolicy.ALL.policy());
    }

    @Test
    void theClientContributesTheApolloNpmDependenciesAndImports() {
        List<String> dependencies = Arrays.stream(INgGraphQLClient.class.getAnnotationsByType(TsDependency.class))
                .map(d -> d.value() + "@" + d.version())
                .toList();

        assertEquals(Set.of("apollo-angular@^14.2.0", "@apollo/client@^4.2.3", "graphql@^16.9.0"), Set.copyOf(dependencies));
        assertTrue(Arrays.stream(INgGraphQLClient.class.getAnnotationsByType(NgImportReference.class))
                .anyMatch(r -> r.value().equals("Apollo, gql") && r.reference().equals("apollo-angular")));
    }

    @Test
    void theOperationIsEmbeddedInATemplateLiteralWithBackticksDollarBracesAndBackslashesEscaped() {
        String document = new SearchQuery().fields().stream().filter(f -> f.contains("gql`")).findFirst().orElseThrow();

        assertTrue(document.contains("\\`tick\\`"), document);
        assertTrue(document.contains("\\${dollar}"), document);
        assertTrue(document.contains("\\\\ slash"), document);
        // only the delimiting pair of backticks is unescaped
        assertEquals(2, document.replace("\\`", "").chars().filter(c -> c == '`').count(), document);
    }

    @Test
    void defaultVariablesAreMergedUnderRuntimeVariablesWithTheNameEscaped() {
        String merge = new SearchQuery().methods().stream().filter(m -> m.startsWith("private mergeVariables")).findFirst().orElseThrow();

        assertTrue(merge.contains("'o\\'brien': 'x',"), merge);
        assertTrue(merge.contains("'limit': 10,"), merge);
        assertTrue(merge.contains("return { ...defaults, ...(variables ?? {}) };"), "runtime variables take precedence: " + merge);
    }

    @Test
    void withoutDefaultVariablesTheRuntimeVariablesAreUsedAsIs() {
        String merge = new PlainQuery().methods().stream().filter(m -> m.startsWith("private mergeVariables")).findFirst().orElseThrow();

        assertTrue(merge.contains("return variables ?? {};"), merge);
        assertFalse(merge.contains("defaults"), merge);
    }

    @Test
    void theRepeatedVariableAnnotationsAreCollectedByTheContainer() {
        assertEquals(2, SearchQuery.class.getAnnotationsByType(NgGraphQLVariable.class).length);
        assertNotNull(SearchQuery.class.getAnnotation(NgGraphQLVariables.class));
    }

    @Test
    void pollingIsOnlyWiredIntoTheWatchQueryWhenEnabled() {
        String enabled = join(new SearchQuery().methods());
        String disabled = join(new PlainQuery().methods());

        assertTrue(enabled.contains("pollInterval: this.pollingIntervalMs,"), enabled);
        assertTrue(enabled.contains("this.polling.set(true);"), enabled);
        assertFalse(disabled.contains("pollInterval"), disabled);
        assertTrue(join(new SearchQuery().fields()).contains("private pollingIntervalMs = 5000;"));
        assertTrue(join(new PlainQuery().fields()).contains("private pollingIntervalMs = 30000;"));
    }

    @Test
    void theFetchAndErrorPoliciesAreEmittedAsApolloStrings() {
        String query = join(new SearchQuery().methods());

        assertTrue(query.contains("fetchPolicy: 'network-only',"), query);
        assertTrue(query.contains("errorPolicy: 'ignore',"), query);
        assertTrue(join(new PlainQuery().methods()).contains("fetchPolicy: 'cache-first',"));
    }

    @Test
    void anArrayResponseIsTypedWithTheTypeScriptFilenameOfTheDataTypeAndStartsAsAnEmptyArray() {
        String fields = join(new SearchQuery().fields());

        assertTrue(fields.contains("readonly data: WritableSignal<"), fields);
        assertTrue(fields.contains("[]> = signal<"), fields);
        assertTrue(fields.contains(">([]);"), "arrays start empty rather than undefined: " + fields);
        assertFalse(fields.contains("| undefined"), fields);
        assertTrue(join(new PlainQuery().fields()).contains("WritableSignal<any | undefined> = signal<any | undefined>(undefined);"));
    }

    @Test
    void theResponseTypeIsImportedWhenOneIsGivenAndOtherwiseNoImportIsAdded(@org.junit.jupiter.api.io.TempDir java.nio.file.Path app) {
        // relative import paths are computed against the application being generated
        com.jwebmp.core.base.angular.client.services.interfaces.IComponent.getCurrentAppFile().set(app.toFile());
        List<NgImportReference> withType = new SearchQuery().getAllImportAnnotations();
        List<NgImportReference> withoutType = new PlainQuery().getAllImportAnnotations();

        assertTrue(withType.size() > withoutType.size(), "the data type needs an import: " + withType + " vs " + withoutType);
    }

    @Test
    void aMutationOnlyGetsMutateAndNeverFetchesOnCreate() {
        SaveMutation mutation = new SaveMutation();
        String methods = join(mutation.methods());

        assertTrue(methods.contains("mutate(variables?: Record<string, any>): void {"), methods);
        assertTrue(methods.contains("this.apollo.mutate<"), methods);
        assertFalse(methods.contains("execute("), methods);
        assertFalse(methods.contains("refetch("), methods);
        assertFalse(methods.contains("startPolling("), methods);
        assertFalse(methods.contains("subscribe(variables"), methods);
        assertFalse(join(mutation.constructorBody()).contains("this.mutate"), "mutations never auto execute");
        assertFalse(join(mutation.fields()).contains("queryRef"), "mutations carry no query handle");
    }

    @Test
    void aQueryOnlyGetsTheQueryTriggersAndTheQueryHandle() {
        String methods = join(new PlainQuery().methods());

        assertTrue(methods.contains("execute(variables?: Record<string, any>): void {"), methods);
        assertTrue(methods.contains("refetch("), methods);
        assertTrue(methods.contains("startPolling("), methods);
        assertTrue(methods.contains("stopPolling(): void {"), methods);
        assertFalse(methods.contains("mutate("), methods);
        assertTrue(join(new PlainQuery().fields()).contains("private queryRef?: any;"));
    }

    @Test
    void everyServiceUnsubscribesOnDestroyAndRegistersTheDestroyHook() {
        PlainQuery query = new PlainQuery();

        assertTrue(join(query.constructorBody()).contains("this.destroyRef.onDestroy(() => {"));
        assertTrue(join(query.methods()).contains("ngOnDestroy(): void {"));
        assertEquals(1, query.methods().stream().filter(m -> m.startsWith("ngOnDestroy")).count());
    }

    @Test
    void aClassWithoutTheAnnotationHasNoAnnotationAndCannotRenderADecorator() {
        Unannotated client = new Unannotated();

        assertNull(client.getAnnotation());
        assertThrows(NullPointerException.class, client::decorators);
    }

    @Test
    void theScanModuleIncludesTheModuleSoAnnotatedClientsAreDiscovered() {
        assertEquals(Set.of("com.jwebmp.angular.graphql"), new AngularGraphQLScanModule().includeModules());
    }
}
