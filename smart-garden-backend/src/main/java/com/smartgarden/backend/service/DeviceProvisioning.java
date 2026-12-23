package com.smartgarden.backend.service;

import com.smartgarden.backend.exception.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.UUID;

@Service
public class DeviceProvisioning {
	private static final int PASSWORD_HASH_ITERATIONS = 220_000;
	private static final int PASSWORD_HASH_BITS = 512;
	private static final int PASSWORD_SALT_BYTES = 32;

	private final DeviceRegistry registry;
	private final TransactionTemplate transactions;
	private final Path credentials;
	private final String host;
	private final int port;
	private final SecureRandom random = new SecureRandom();

	public DeviceProvisioning(DeviceRegistry registry, TransactionTemplate transactions,
			@Value("${app.provisioning.credentials:}") String credentials,
			@Value("${app.provisioning.host:}") String host,
			@Value("${app.provisioning.port:1883}") int port) {
		this.registry = registry;
		this.transactions = transactions;
		this.credentials = credentials.isBlank() ? null : Path.of(credentials).toAbsolutePath();
		this.host = host;
		this.port = port;
	}

	public boolean enabled() {
		return credentials != null && !host.isBlank();
	}

	public record Registration(String deviceId, String displayName, String mqttHost, int mqttPort,
			String mqttUsername, String mqttPassword) {}

	// There is one writer per broker. Serialize the file replacement and the associated DB commit.
	public synchronized Registration create(String displayName, Long ownerId) {
		if (!enabled()) {
			throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "MQTT_PROVISIONING_DISABLED",
					"Cấp tài khoản MQTT tự động chưa được bật.");
		}
		String id = "esp-" + UUID.randomUUID().toString().replace("-", "").substring(0, 24);
		String password = newPassword();
		boolean[] written = {false};
		try {
			return transactions.execute(status -> {
				var device = registry.register(id, displayName, ownerId);
				updateAccount(id, password, false);
				written[0] = true;
				return new Registration(id, device.getDisplayName(), host, port, id, password);
			});
		} catch (RuntimeException ex) {
			if (written[0]) {
				try {
					updateAccount(id, null, false);
				} catch (RuntimeException rollbackFailure) {
					ex.addSuppressed(rollbackFailure);
				}
			}
			throw ex;
		}
	}

	public synchronized Registration rotate(String id, Long ownerId) {
		registry.requireOwned(id, ownerId);
		if (!enabled() || !id.matches("esp-[a-f0-9]{24}")) {
			throw new ApiException(HttpStatus.NOT_FOUND, "MANAGED_MQTT_DEVICE_NOT_FOUND",
					"Thiết bị này chưa được cấp tài khoản MQTT tự động.");
		}
		String password = newPassword();
		updateAccount(id, password, true);
		return new Registration(id, registry.require(id).getDisplayName(), host, port, id, password);
	}

	private String newPassword() {
		byte[] secret = new byte[32];
		random.nextBytes(secret);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(secret);
	}

	private String hashPassword(String password) throws GeneralSecurityException {
		byte[] salt = new byte[PASSWORD_SALT_BYTES];
		random.nextBytes(salt);
		return formatPasswordHash(password, salt, PASSWORD_HASH_ITERATIONS);
	}

	// HiveMQ File RBAC expects Base64(salt):iterations:Base64(PBKDF2-HMAC-SHA512).
	static String formatPasswordHash(String password, byte[] salt, int iterations) throws GeneralSecurityException {
		var spec = new PBEKeySpec(password.toCharArray(), salt, iterations, PASSWORD_HASH_BITS);
		try {
			var encoder = Base64.getEncoder();
			byte[] hash = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA512").generateSecret(spec).getEncoded();
			return encoder.encodeToString(salt) + ":" + iterations + ":" + encoder.encodeToString(hash);
		} finally {
			spec.clearPassword();
		}
	}

	private void updateAccount(String username, String password, boolean replace) {
		try {
			var factory = DocumentBuilderFactory.newInstance();
			factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
			factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
			factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
			Document document = factory.newDocumentBuilder().parse(credentials.toFile());
			Element root = document.getDocumentElement();
			if (!"file-rbac".equals(root.getTagName()) || root.getElementsByTagName("users").getLength() != 1) {
				throw new IllegalStateException("Invalid HiveMQ credentials document");
			}
			Element users = (Element) root.getElementsByTagName("users").item(0);
			var names = users.getElementsByTagName("name");
			for (int i = 0; i < names.getLength(); i++) {
				if (username.equals(names.item(i).getTextContent())) {
					Element user = (Element) names.item(i).getParentNode();
					if (replace && "device".equals(user.getElementsByTagName("id").item(0).getTextContent())) {
						user.getElementsByTagName("password").item(0).setTextContent(hashPassword(password));
						write(document);
						return;
					}
					if (password != null) throw new IllegalStateException("MQTT username already exists");
					users.removeChild(user);
					write(document);
					return;
				}
			}
			if (replace) {
				throw new ApiException(HttpStatus.NOT_FOUND, "MANAGED_MQTT_DEVICE_NOT_FOUND",
						"Không tìm thấy tài khoản MQTT của thiết bị.");
			}
			if (password != null) {
				Element user = document.createElement("user");
				users.appendChild(user);
				appendText(document, user, "name", username);
				appendText(document, user, "password", hashPassword(password));
				Element roles = document.createElement("roles");
				user.appendChild(roles);
				appendText(document, roles, "id", "device");
				write(document);
			}
		} catch (ApiException ex) {
			throw ex;
		} catch (Exception ex) {
			throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "MQTT_PROVISIONING_FAILED",
					"Chưa cấp được tài khoản MQTT. Thử lại sau.");
		}
	}

	private void write(Document document) throws Exception {
		Path directory = credentials.getParent();
		Path temporary = Files.createTempFile(directory, ".credentials-", ".xml",
				PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-r-----")));
		try {
			var factory = TransformerFactory.newInstance();
			factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
			factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_STYLESHEET, "");
			factory.newTransformer().transform(new DOMSource(document), new StreamResult(temporary.toFile()));
			Files.move(temporary, credentials, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
		} finally {
			Files.deleteIfExists(temporary);
		}
	}

	private static void appendText(Document document, Element parent, String name, String value) {
		Element element = document.createElement(name);
		element.setTextContent(value);
		parent.appendChild(element);
	}
}
