-- listing: properties.address_line follows the API contract (PropertyInput.addressLine maxLength 300).
ALTER TABLE properties MODIFY address_line VARCHAR(300) NULL;
