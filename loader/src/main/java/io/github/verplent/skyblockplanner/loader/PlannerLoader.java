package io.github.verplent.skyblockplanner.loader;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.LanguageAdapter;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.metadata.ModDependency;
import net.fabricmc.loader.impl.FabricLoaderImpl;
import net.fabricmc.loader.impl.ModContainerImpl;
import net.fabricmc.loader.impl.discovery.ModCandidateImpl;
import net.fabricmc.loader.impl.launch.FabricLauncherBase;
import net.fabricmc.loader.impl.metadata.LoaderModMetadata;
import net.fabricmc.loader.impl.metadata.ModMetadataParser;
import net.fabricmc.loader.impl.metadata.ParseMetadataException;
import net.fabricmc.loader.impl.metadata.VersionOverrides;
import net.fabricmc.loader.impl.util.log.Log;
import net.fabricmc.loader.impl.util.log.LogCategory;

/**
 * Adds the newest build of the mod to the game while it starts.
 *
 * <p>It is not really a language adapter. Fabric creates those after it has found all mods, but before it reads their
 * mixins, resources and entrypoints. A mod that is added here is therefore a mod like any other. There is no official
 * way to do that, so this uses parts of Fabric Loader that can change. If they do, the game starts without the planner.
 */
public final class PlannerLoader implements LanguageAdapter {
	/** Fabric keeps these messages until the game has its log. */
	private static final LogCategory LOG = LogCategory.createCustom("SkyBlockPlannerLoader");
	private static final String NAME = "SkyBlock Planner Loader: ";
	private static final String MOD = "skyblock-planner";
	private static final String RELEASES = "https://github.com/verplent/skyplanermod/releases/";
	/** The test of the loader has its own builds. */
	private static final String SOURCE = System.getProperty("skyblock-planner.builds");

	public PlannerLoader() {
		try {
			load();
		} catch (IOException | ReflectiveOperationException | RuntimeException | LinkageError e) {
			Log.error(LOG, NAME + "The planner could not be loaded", e);
		}
	}

	@Override
	public <T> T create(ModContainer mod, String value, Class<T> type) {
		throw new UnsupportedOperationException();
	}

	private static void load() throws IOException, ReflectiveOperationException {
		if (FabricLoader.getInstance().isModLoaded(MOD)) {
			Log.warn(LOG, NAME + "The mods folder also has the planner itself. Delete that jar to get new versions automatically.");
			return;
		}
		Path folder = FabricLoader.getInstance().getConfigDir().resolve(MOD);
		String builds = SOURCE != null ? SOURCE : RELEASES + (wantsActionsBuilds(folder.resolve("settings.json")) ? "download/actions-build/" : "latest/download/");
		byte[] info;
		try (InputStream in = resource("build.properties")) {
			info = in.readAllBytes();
		}
		// Each Minecraft version has its own builds.
		var values = new Properties();
		values.load(new ByteArrayInputStream(info));
		String minecraft = values.getProperty("minecraft", "");
		if (!minecraft.matches("\\d{1,9}(\\.\\d{1,9}){1,2}")) throw new IOException("No Minecraft version in the loader");
		var loader = new Builds(folder.resolve("builds"), URI.create(builds), "build-" + minecraft + ".properties", Duration.ofSeconds(60),
				message -> Log.info(LOG, NAME + message));
		List<Path> jars;
		try (InputStream jar = resource("planner.jar")) {
			jars = loader.choose(Builds.Build.parse(info), jar);
		}
		for (Path jar : jars) {
			boolean builtIn = jar.equals(jars.getLast());
			LoaderModMetadata mod;
			try {
				mod = read(jar);
			} catch (IOException e) {
				if (builtIn) throw e;
				Log.warn(LOG, NAME + "Could not read " + jar.getFileName() + ": " + e);
				continue;
			}
			String missing = missing(mod);
			if (missing != null) {
				Log.warn(LOG, NAME + "Version " + mod.getVersion() + " needs " + missing);
				continue;
			}
			if (!builtIn && !loader.mayStart(jar)) {
				Log.warn(LOG, NAME + "The game did not start with version " + mod.getVersion() + " last time, so it is left out once");
				continue;
			}
			add(jar, mod);
			Log.info(LOG, NAME + "Loaded version " + mod.getVersion());
			return;
		}
	}

	private static InputStream resource(String name) throws IOException {
		InputStream in = PlannerLoader.class.getResourceAsStream("/skyblock-planner-loader/" + name);
		if (in == null) throw new IOException("Missing " + name);
		return in;
	}

	/** The switch in the planner's settings. The game's JSON library is not there yet. */
	private static boolean wantsActionsBuilds(Path settings) throws IOException {
		return Files.exists(settings) && Pattern.compile("\"channel\"\\s*:\\s*\"actions\"").matcher(Files.readString(settings)).find();
	}

	private static LoaderModMetadata read(Path jar) throws IOException {
		try (var zip = new ZipFile(jar.toFile())) {
			var entry = zip.getEntry("fabric.mod.json");
			if (entry == null) throw new IOException("Not a mod");
			try (InputStream in = zip.getInputStream(entry)) {
				return ModMetadataParser.parseMetadata(in, jar.toString(), List.of(), new VersionOverrides(),
						FabricLoaderImpl.INSTANCE.getDependencyOverrides(), false);
			}
		} catch (ParseMetadataException e) {
			throw new IOException(e);
		}
	}

	/** Fabric has already checked the other mods, so it does not look at what this one needs. */
	private static String missing(LoaderModMetadata mod) {
		for (ModDependency needed : mod.getDependencies()) {
			if (needed.getKind() != ModDependency.Kind.DEPENDS) continue;
			var found = FabricLoader.getInstance().getModContainer(needed.getModId());
			if (found.isEmpty() || !needed.matches(found.get().getMetadata().getVersion())) return needed.getModId() + " " + needed.getVersionRequirements();
		}
		return null;
	}

	@SuppressWarnings("unchecked")
	private static void add(Path jar, LoaderModMetadata mod) throws ReflectiveOperationException {
		var create = ModCandidateImpl.class.getDeclaredMethod("createPlain", List.class, LoaderModMetadata.class, boolean.class, Collection.class);
		create.setAccessible(true);
		var mods = FabricLoaderImpl.class.getDeclaredField("mods");
		mods.setAccessible(true);
		var byId = FabricLoaderImpl.class.getDeclaredField("modMap");
		byId.setAccessible(true);
		ModContainerImpl container;
		try {
			container = new ModContainerImpl((ModCandidateImpl) create.invoke(null, List.of(jar), mod, false, List.of()));
		} catch (InvocationTargetException e) {
			throw new IllegalStateException(e.getCause());
		}
		// Fabric is going through the old list right now.
		var all = new ArrayList<>((List<ModContainerImpl>) mods.get(FabricLoaderImpl.INSTANCE));
		all.add(container);
		FabricLauncherBase.getLauncher().addToClassPath(jar);
		((Map<String, ModContainerImpl>) byId.get(FabricLoaderImpl.INSTANCE)).put(mod.getId(), container);
		mods.set(FabricLoaderImpl.INSTANCE, all);
	}
}
